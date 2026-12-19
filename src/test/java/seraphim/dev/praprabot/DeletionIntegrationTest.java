package seraphim.dev.praprabot;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.listing.EventListEntryRepository;
import seraphim.dev.praprabot.listing.EventListVersionRepository;
import seraphim.dev.praprabot.listing.ListService;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.participant.DeletionOutcome;
import seraphim.dev.praprabot.participant.DeletionService;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.preference.Preference;
import seraphim.dev.praprabot.preference.PreferenceRepository;
import seraphim.dev.praprabot.preference.PreferenceValue;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.RegistrationService;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
@TestPropertySource(properties = {
        "app.game.first-event-start=2030-01-01T00:00:00Z",
        "app.game.timezone=UTC",
        "app.telegram.enabled=false",
        "app.scheduler.enabled=false"
})
class DeletionIntegrationTest {

    private static final AtomicLong TELEGRAM_IDS = new AtomicLong(97_000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private EventRepository events;

    @Autowired
    private UserRepository users;

    @Autowired
    private RegionRepository regions;

    @Autowired
    private ParticipantRepository participants;

    @Autowired
    private EventParticipantRepository registrations;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private PairConfirmationRepository confirmations;

    @Autowired
    private PreferenceRepository preferences;

    @Autowired
    private ListService lists;

    @Autowired
    private EventListVersionRepository listVersions;

    @Autowired
    private EventListEntryRepository listEntries;

    @Autowired
    private DeletionService deletionService;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private AuditService audit;

    @Test
    void threeMissesDeleteAndParticipationResetsCounter() {
        Instant now = Instant.now();
        GameEvent event = event(now.minus(Duration.ofHours(1)));
        Participant missed = participant("Пропуск", now.minus(Duration.ofDays(2)), event, false);
        missed.setMissedConditions(2);
        participants.save(missed);
        Participant active = participant("Активный", now.minus(Duration.ofDays(2)), event, true);
        active.setMissedConditions(2);
        participants.save(active);
        Participant recent = participant("Новый", now, event, false);
        preferences.save(new Preference(event.getId(), missed.getId(), active.getId(),
                PreferenceValue.POSITIVE, now));

        deletionService.processMisses(event, now);

        Participant deleted = participants.findById(missed.getId()).orElseThrow();
        assertThat(deleted.isDeleted()).isTrue();
        assertThat(deleted.fullName()).isEqualTo("Удалённый участник");
        assertThat(deleted.getContact()).isEqualTo("—");
        assertThat(deleted.getTelegramAccount()).isNull();
        assertThat(preferences.findByEventIdAndParticipantId(event.getId(), missed.getId())).isEmpty();
        assertThat(audit.latest(20)).extracting(log -> log.getAction()).contains("PARTICIPANT_DELETED");

        assertThat(participants.findById(active.getId()).orElseThrow().getMissedConditions()).isZero();
        assertThat(participants.findById(active.getId()).orElseThrow().isDeleted()).isFalse();
        assertThat(participants.findById(recent.getId()).orElseThrow().getMissedConditions()).isZero();
        assertThat(participants.findById(recent.getId()).orElseThrow().isDeleted()).isFalse();
    }

    @Test
    void selfDeletionImmediatelyDissolvesPendingPairAndRebuildsLists() {
        Instant now = Instant.now();
        GameEvent event = event(now.minus(Duration.ofHours(1)));
        List<Participant> created = createParticipants(event, 3);
        lists.createVersion(event, "INITIAL");
        assertThat(listEntries.count()).isEqualTo(6);
        Pair pair = pairs.save(Pair.pending(event.getId(), created.get(0).getId(), created.get(1).getId(), now));
        confirmations.save(PairConfirmation.pending(pair.getId(), created.get(0).getId()));
        confirmations.save(PairConfirmation.pending(pair.getId(), created.get(1).getId()));
        registrations.findByEventIdAndParticipantId(event.getId(), created.get(0).getId()).orElseThrow()
                .markMatched(now);
        registrations.findByEventIdAndParticipantId(event.getId(), created.get(1).getId()).orElseThrow()
                .markMatched(now);

        DeletionOutcome outcome = deletionService.requestSelfDeletion(created.get(0),
                created.get(0).getTelegramAccount());

        assertThat(outcome.deferred()).isFalse();
        assertThat(participants.findById(created.get(0).getId()).orElseThrow().isDeleted()).isTrue();
        Pair dissolved = pairs.findById(pair.getId()).orElseThrow();
        assertThat(dissolved.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(dissolved.getDissolutionReason()).isEqualTo(DissolutionReason.DELETED);
        EventParticipant partner = registrations
                .findByEventIdAndParticipantId(event.getId(), created.get(1).getId()).orElseThrow();
        assertThat(partner.getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(partner.getTemporaryPriority()).isEqualTo(1);
        assertThat(listVersions.findTopByEventIdOrderByVersionDesc(event.getId()).orElseThrow().getVersion())
                .isEqualTo(2);
        assertThat(listEntries.count()).isEqualTo(8);
    }

    @Test
    void confirmedPairDeletionIsDeferredUntilConditionEnd() {
        Instant now = Instant.now();
        GameEvent event = event(now.minus(Duration.ofHours(1)));
        List<Participant> created = createParticipants(event, 2);
        Pair pair = pairs.save(Pair.pending(event.getId(), created.get(0).getId(), created.get(1).getId(), now));
        pair.confirm(now);
        registrations.findByEventIdAndParticipantId(event.getId(), created.get(0).getId()).orElseThrow()
                .markConfirmed(now);
        registrations.findByEventIdAndParticipantId(event.getId(), created.get(1).getId()).orElseThrow()
                .markConfirmed(now);

        DeletionOutcome outcome = deletionService.requestSelfDeletion(created.get(0),
                created.get(0).getTelegramAccount());

        assertThat(outcome.deferred()).isTrue();
        assertThat(outcome.dueAt()).isEqualTo(event.getEndAt());
        Participant requested = participants.findById(created.get(0).getId()).orElseThrow();
        assertThat(requested.isDeleted()).isFalse();
        assertThat(requested.getDeletionRequestedAt()).isNotNull();

        deletionService.processDueDeletions(event.getEndAt());

        Participant deleted = participants.findById(created.get(0).getId()).orElseThrow();
        assertThat(deleted.isDeleted()).isTrue();
        assertThat(registrations.findByEventIdAndParticipantId(event.getId(), created.get(0).getId())
                .orElseThrow().getStatus()).isEqualTo(ParticipantStatus.CONFIRMED);
    }

    @Test
    void newRegistrationCancelsDeferredDeletion() {
        Instant now = Instant.now();
        GameEvent current = event(now.minus(Duration.ofHours(1)));
        List<Participant> created = createParticipants(current, 2);
        Pair pair = pairs.save(Pair.pending(current.getId(), created.get(0).getId(), created.get(1).getId(), now));
        pair.confirm(now);
        registrations.findByEventIdAndParticipantId(current.getId(), created.get(0).getId()).orElseThrow()
                .markConfirmed(now);
        registrations.findByEventIdAndParticipantId(current.getId(), created.get(1).getId()).orElseThrow()
                .markConfirmed(now);
        GameEvent next = event(now.plus(Duration.ofDays(2)));

        deletionService.requestSelfDeletion(created.get(0), created.get(0).getTelegramAccount());
        Participant requested = participants.findById(created.get(0).getId()).orElseThrow();
        assertThat(requested.getDeletionRequestedAt()).isNotNull();

        registrationService.register(requested);

        Participant reloaded = participants.findById(created.get(0).getId()).orElseThrow();
        assertThat(reloaded.getDeletionRequestedAt()).isNull();
        assertThat(reloaded.getDeletionDueAt()).isNull();
        assertThat(registrations.findByEventIdAndParticipantId(next.getId(), reloaded.getId())).isPresent();
        deletionService.processDueDeletions(current.getEndAt());
        assertThat(participants.findById(reloaded.getId()).orElseThrow().isDeleted()).isFalse();
    }

    private GameEvent event(Instant startAt) {
        Instant now = Instant.now();
        return events.save(GameEvent.schedule(EventTimeline.startingAt(startAt), "UTC", EventStatus.ACTIVE, now));
    }

    private List<Participant> createParticipants(GameEvent event, int count) {
        Instant now = Instant.now();
        Region region = regions.findByNameIgnoreCase("Центральный").orElseThrow();
        List<Participant> created = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            User user = users.save(new User(TELEGRAM_IDS.incrementAndGet(),
                    "delete-" + TELEGRAM_IDS.get(), "First", "Last", now));
            Participant participant = participants.save(new Participant(
                    "Last" + TELEGRAM_IDS.get(), "First" + TELEGRAM_IDS.get(), null, region,
                    "contact-" + TELEGRAM_IDS.get(), true, user, user, now.minus(Duration.ofDays(2))));
            registrations.save(new EventParticipant(event, participant, now));
            created.add(participant);
        }
        return created;
    }

    private Participant participant(String lastName, Instant createdAt, GameEvent event, boolean register) {
        Instant now = Instant.now();
        User user = users.save(new User(TELEGRAM_IDS.incrementAndGet(),
                "delete-" + TELEGRAM_IDS.get(), "First", lastName, now));
        Region region = regions.findByNameIgnoreCase("Центральный").orElseThrow();
        Participant participant = participants.save(new Participant(lastName, "Участник", null, region,
                "contact-" + TELEGRAM_IDS.get(), true, user, user, createdAt));
        if (register) {
            registrations.save(new EventParticipant(event, participant, now));
        }
        return participant;
    }
}
