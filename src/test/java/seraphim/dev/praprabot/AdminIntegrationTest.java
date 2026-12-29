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
import seraphim.dev.praprabot.admin.AdminEventView;
import seraphim.dev.praprabot.admin.AdminPair;
import seraphim.dev.praprabot.admin.AdminParticipant;
import seraphim.dev.praprabot.admin.AdminService;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.matching.PairingService;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Duration;
import java.time.Instant;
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
class AdminIntegrationTest {

    private static final AtomicLong TELEGRAM_IDS = new AtomicLong(71_000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private AdminService adminService;

    @Autowired
    private PairingService pairingService;

    @Autowired
    private EventRepository events;

    @Autowired
    private EventParticipantRepository participants;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private UserRepository users;

    @Test
    void showsCurrentEventStateAndParticipants() {
        GameEvent event = createEvent();
        createParticipants(event, 3);
        pairingService.runPrimaryMatching(event.getId());

        AdminEventView view = adminService.currentEvent().orElseThrow();

        assertThat(view.event().getId()).isEqualTo(event.getId());
        assertThat(view.matched()).isEqualTo(2);
        assertThat(view.registered()).isEqualTo(1);
        assertThat(view.pendingPairs()).isEqualTo(1);

        List<AdminParticipant> participants = adminService.participants(event.getId());
        assertThat(participants).hasSize(3);
        assertThat(participants).extracting(AdminParticipant::name).doesNotContainNull();

        List<AdminPair> pairs = adminService.pairs(event.getId());
        assertThat(pairs).hasSize(1);
        assertThat(pairs.getFirst().first()).startsWith("@");
    }

    @Test
    void emergencyCancellationDissolvesPairsAndCancelsAllParticipants() {
        GameEvent event = createEvent();
        createParticipants(event, 7);
        List<Pair> createdPairs = pairingService.runPrimaryMatching(event.getId()).createdPairs();
        assertThat(createdPairs).hasSize(3);

        Instant now = Instant.now();
        Pair confirmedPair = createdPairs.getFirst();
        confirmedPair.confirm(now);
        participants.findByEventIdAndUserId(event.getId(), confirmedPair.getUser1Id())
                .orElseThrow().markConfirmed(now);
        participants.findByEventIdAndUserId(event.getId(), confirmedPair.getUser2Id())
                .orElseThrow().markConfirmed(now);

        Pair thirdPair = createdPairs.get(2);
        participants.findByEventIdAndUserId(event.getId(), thirdPair.getUser1Id())
                .orElseThrow().markWithoutPair(now);

        GameEvent cancelled = adminService.cancelCurrentEvent();

        assertThat(cancelled.getId()).isEqualTo(event.getId());
        assertThat(events.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(EventStatus.CANCELLED);

        List<EventParticipant> eventParticipants = participants.findByEventIdAndStatusIn(
                event.getId(), List.of(ParticipantStatus.values()));
        assertThat(eventParticipants).hasSize(7);
        assertThat(eventParticipants).extracting(EventParticipant::getStatus)
                .containsOnly(ParticipantStatus.CANCELLED);
        assertThat(eventParticipants).allMatch(participant -> !participant.isPriority());
        assertThat(eventParticipants).allMatch(participant -> participant.getPrioritySource() == null);

        List<Pair> eventPairs = pairs.findByEventIdOrderById(event.getId());
        assertThat(eventPairs).hasSize(3);
        assertThat(eventPairs).extracting(Pair::getStatus).containsOnly(PairStatus.DISSOLVED);
        assertThat(eventPairs).extracting(Pair::getDissolutionReason)
                .containsOnly(DissolutionReason.EVENT_CANCELLED);
    }

    private GameEvent createEvent() {
        Instant now = Instant.now();
        GameEvent event = GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(25))), "UTC", EventStatus.ACTIVE, now);
        return events.save(event);
    }

    private void createParticipants(GameEvent event, int count) {
        Instant now = Instant.now();
        for (int index = 0; index < count; index++) {
            User user = users.save(new User(
                    TELEGRAM_IDS.incrementAndGet(), "admin-" + TELEGRAM_IDS.get(), "First", "Last", now));
            participants.save(new EventParticipant(event, user, null, now));
        }
    }
}
