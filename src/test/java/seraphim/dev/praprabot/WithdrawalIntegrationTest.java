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
import seraphim.dev.praprabot.common.exception.ConfirmedPairImmutableException;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.confirmation.WithdrawalService;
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
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
@TestPropertySource(properties = {
        "app.game.first-event-start=2030-01-01T00:00:00Z",
        "app.game.timezone=UTC",
        "app.telegram.enabled=false",
        "app.scheduler.enabled=false"
})
class WithdrawalIntegrationTest {

    private static final AtomicLong TELEGRAM_IDS = new AtomicLong(81_000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private EventRepository events;

    @Autowired
    private ParticipantRepository participants;

    @Autowired
    private UserRepository users;

    @Autowired
    private RegionRepository regions;

    @Autowired
    private EventParticipantRepository registrations;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private PairConfirmationRepository confirmations;

    @Autowired
    private WithdrawalService withdrawalService;

    @Autowired
    private ListService listService;

    @Autowired
    private EventListVersionRepository listVersions;

    @Autowired
    private EventListEntryRepository listEntries;

    @Test
    void withdrawalRemovesParticipantAndRebuildsLists() {
        GameEvent event = createPreferencesEvent();
        List<Participant> created = createParticipants(event, 3);
        listService.createVersion(event, "INITIAL");
        assertThat(listEntries.count()).isEqualTo(6);

        withdrawalService.withdraw(created.getFirst());

        assertThat(registrations.findByEventIdAndParticipantId(event.getId(), created.getFirst().getId())
                .orElseThrow().getStatus()).isEqualTo(ParticipantStatus.WITHDRAWN);
        assertThat(listVersions.findTopByEventIdOrderByVersionDesc(event.getId()).orElseThrow().getVersion())
                .isEqualTo(2);
        assertThat(listEntries.count()).isEqualTo(8);
    }

    @Test
    void withdrawalDissolvesPendingPairAndPrioritizesPartner() {
        GameEvent event = createPreferencesEvent();
        List<Participant> created = createParticipants(event, 2);
        Participant first = created.get(0);
        Participant second = created.get(1);
        Pair pair = pairs.save(Pair.pending(event.getId(), first.getId(), second.getId(), Instant.now()));
        confirmations.save(PairConfirmation.pending(pair.getId(), first.getId()));
        confirmations.save(PairConfirmation.pending(pair.getId(), second.getId()));
        registrations.findByEventIdAndParticipantId(event.getId(), first.getId()).orElseThrow()
                .markMatched(Instant.now());
        registrations.findByEventIdAndParticipantId(event.getId(), second.getId()).orElseThrow()
                .markMatched(Instant.now());

        withdrawalService.withdraw(first);

        Pair dissolved = pairs.findById(pair.getId()).orElseThrow();
        assertThat(dissolved.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(dissolved.getDissolutionReason()).isEqualTo(DissolutionReason.WITHDRAWN);
        EventParticipant partnerRegistration = registrations
                .findByEventIdAndParticipantId(event.getId(), second.getId()).orElseThrow();
        assertThat(partnerRegistration.getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(partnerRegistration.getTemporaryPriority()).isEqualTo(1);
        assertThat(listVersions.findTopByEventIdOrderByVersionDesc(event.getId())).isPresent();
    }

    @Test
    void confirmedPairCannotBeWithdrawn() {
        GameEvent event = createPreferencesEvent();
        List<Participant> created = createParticipants(event, 2);
        Pair pair = pairs.save(Pair.pending(event.getId(), created.get(0).getId(), created.get(1).getId(),
                Instant.now()));
        pair.confirm(Instant.now());
        registrations.findByEventIdAndParticipantId(event.getId(), created.get(0).getId()).orElseThrow()
                .markConfirmed(Instant.now());
        registrations.findByEventIdAndParticipantId(event.getId(), created.get(1).getId()).orElseThrow()
                .markConfirmed(Instant.now());

        assertThatThrownBy(() -> withdrawalService.withdraw(created.get(0)))
                .isInstanceOf(ConfirmedPairImmutableException.class);
    }

    private GameEvent createPreferencesEvent() {
        Instant now = Instant.now();
        return events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(1))), "UTC", EventStatus.ACTIVE, now));
    }

    private List<Participant> createParticipants(GameEvent event, int count) {
        Instant now = Instant.now();
        Region region = regions.findByNameIgnoreCase("Центральный").orElseThrow();
        List<Participant> created = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            User user = users.save(new User(
                    TELEGRAM_IDS.incrementAndGet(), "withdraw-" + TELEGRAM_IDS.get(), "First", "Last", now));
            Participant participant = participants.save(new Participant(
                    "Last" + TELEGRAM_IDS.get(), "First" + TELEGRAM_IDS.get(), null, region,
                    "contact-" + TELEGRAM_IDS.get(), true, user, user, now));
            registrations.save(new EventParticipant(event, participant, now));
            created.add(participant);
        }
        return created;
    }
}
