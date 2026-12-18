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
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventLifecycleService;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStageExecutionRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.listing.EventListEntryRepository;
import seraphim.dev.praprabot.listing.EventListVersionRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionRepository;
import seraphim.dev.praprabot.pair.PairStatus;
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

/**
 * Проверяет переходы этапов, выполняемые планировщиком, и их идемпотентность.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
@TestPropertySource(properties = {
        "app.game.first-event-start=2030-01-01T00:00:00Z",
        "app.game.timezone=UTC",
        "app.telegram.enabled=false",
        "app.scheduler.enabled=false"
})
class LifecycleIntegrationTest {

    private static final AtomicLong TELEGRAM_IDS = new AtomicLong(61_000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private EventLifecycleService lifecycleService;

    @Autowired
    private EventRepository events;

    @Autowired
    private EventStageExecutionRepository executions;

    @Autowired
    private EventParticipantRepository participants;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private UserRepository users;

    @Autowired
    private EventListVersionRepository listVersions;

    @Autowired
    private EventListEntryRepository listEntries;

    @Autowired
    private ParticipantRepository participantRepository;

    @Autowired
    private RegionRepository regions;

    @Test
    void startsEventAndRunsPrimaryMatchingOnce() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(25)));
        createParticipants(event, 4);

        lifecycleService.processDueEvents();

        assertThat(executions.existsByEventIdAndStage(event.getId(), EventTask.LISTS_OPENED)).isTrue();
        assertThat(executions.existsByEventIdAndStage(event.getId(), EventTask.FIRST_MATCHING)).isTrue();
        assertThat(pairs.findByEventIdAndStatusIn(event.getId(),
                List.of(PairStatus.PENDING, PairStatus.CONFIRMED))).hasSize(2);
        assertThat(participants.findByEventIdAndStatus(event.getId(), ParticipantStatus.MATCHED))
                .hasSize(4);
        assertThat(listVersions.findTopByEventIdOrderByVersionDesc(event.getId())).isPresent();
        assertThat(listEntries.count()).isEqualTo(12);

        lifecycleService.processDueEvents();

        assertThat(pairs.findByEventIdAndStatusIn(event.getId(),
                List.of(PairStatus.PENDING, PairStatus.CONFIRMED))).hasSize(2);
    }

    @Test
    void closesConfirmationWindowAfterDeadlineAndPrioritizesParticipants() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(49)));
        createParticipants(event, 3);

        lifecycleService.processDueEvents();

        assertThat(executions.existsByEventIdAndStage(event.getId(), EventTask.CONFIRMATION_CLOSED))
                .isTrue();
        assertThat(participants.findByEventIdAndStatus(event.getId(), ParticipantStatus.WITHOUT_PAIR))
                .hasSize(3)
                .allMatch(registration -> registration.getParticipant().getWaitingPriority() > 0);
        assertThat(pairs.findByEventIdAndStatusIn(event.getId(),
                List.of(PairStatus.PENDING, PairStatus.CONFIRMED))).isEmpty();
    }

    @Test
    void marksExpiredEventFinished() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofDays(15)));

        lifecycleService.processDueEvents();

        assertThat(events.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(EventStatus.FINISHED);
        assertThat(executions.existsByEventIdAndStage(event.getId(), EventTask.EVENT_FINISHED))
                .isTrue();
    }

    private GameEvent createEvent(Instant startAt) {
        Instant now = Instant.now();
        GameEvent event = GameEvent.schedule(
                EventTimeline.startingAt(startAt), "UTC", EventStatus.ACTIVE, now);
        return events.save(event);
    }

    private List<Participant> createParticipants(GameEvent event, int count) {
        Instant now = Instant.now();
        Region region = regions.findByNameIgnoreCase("Центральный").orElseThrow();
        List<Participant> created = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            User user = users.save(new User(
                    TELEGRAM_IDS.incrementAndGet(), "life-" + TELEGRAM_IDS.get(), "First", "Last", now));
            Participant participant = participantRepository.save(new Participant(
                    "Last" + TELEGRAM_IDS.get(), "First" + TELEGRAM_IDS.get(), null, region,
                    "contact-" + TELEGRAM_IDS.get(), true, user, user, now));
            participants.save(new EventParticipant(event, participant, now));
            created.add(participant);
        }
        return created;
    }
}
