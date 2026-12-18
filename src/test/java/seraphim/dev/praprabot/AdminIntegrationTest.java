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
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.matching.PairingService;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionRepository;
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

    @Autowired
    private ParticipantRepository participantRepository;

    @Autowired
    private RegionRepository regions;

    @Test
    void showsCurrentEventStateAndParticipants() {
        GameEvent event = createEvent();
        createParticipants(event, 3);
        pairingService.runScheduledMatching(event.getId(), EventTask.FIRST_MATCHING);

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
        assertThat(pairs.getFirst().first()).isNotBlank();
    }

    @Test
    void emergencyCancellationDissolvesPairsAndCancelsEvent() {
        GameEvent event = createEvent();
        createParticipants(event, 2);
        Pair pair = pairingService.runScheduledMatching(event.getId(), EventTask.FIRST_MATCHING).createdPairs().getFirst();

        GameEvent cancelled = adminService.cancelCurrentEvent();

        assertThat(cancelled.getId()).isEqualTo(event.getId());
        assertThat(events.findById(event.getId()).orElseThrow().getStatus())
                .isEqualTo(EventStatus.CANCELLED);
        Pair reloaded = pairs.findById(pair.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(seraphim.dev.praprabot.pair.PairStatus.DISSOLVED);
        assertThat(reloaded.getDissolutionReason()).isEqualTo(DissolutionReason.EVENT_CANCELLED);
    }

    private GameEvent createEvent() {
        Instant now = Instant.now();
        GameEvent event = GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(25))), "UTC", EventStatus.ACTIVE, now);
        return events.save(event);
    }

    private void createParticipants(GameEvent event, int count) {
        Instant now = Instant.now();
        Region region = regions.findByNameIgnoreCase("Центральный").orElseThrow();
        for (int index = 0; index < count; index++) {
            User user = users.save(new User(
                    TELEGRAM_IDS.incrementAndGet(), "admin-" + TELEGRAM_IDS.get(), "First", "Last", now));
            Participant participant = participantRepository.save(new Participant(
                    "Last" + TELEGRAM_IDS.get(), "First" + TELEGRAM_IDS.get(), null, region,
                    "contact-" + TELEGRAM_IDS.get(), true, user, user, now));
            participants.save(new EventParticipant(event, participant, now));
        }
    }
}
