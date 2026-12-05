package seraphim.dev.praprabot;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import seraphim.dev.praprabot.common.exception.ConfirmationClosedException;
import seraphim.dev.praprabot.common.exception.ConfirmedPairImmutableException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.confirmation.ConfirmationOutcome;
import seraphim.dev.praprabot.confirmation.ConfirmationService;
import seraphim.dev.praprabot.confirmation.ConfirmationWindowResult;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStageExecutionRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.matching.PairingResult;
import seraphim.dev.praprabot.matching.PairingService;
import seraphim.dev.praprabot.pair.ConfirmationStatus;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairRestrictionRepository;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Полный цикл подтверждения пар на реальном PostgreSQL: подбор, согласие обоих,
 * отказ, повторный подбор, жёсткие запреты и дедлайн 48 часов.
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
class ConfirmationIntegrationTest {

    private static final AtomicLong TELEGRAM_IDS = new AtomicLong(51_000);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private EventRepository events;

    @Autowired
    private EventParticipantRepository participants;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private PairConfirmationRepository confirmations;

    @Autowired
    private PairRestrictionRepository restrictions;

    @Autowired
    private EventStageExecutionRepository executions;

    @Autowired
    private PairingService pairingService;

    @Autowired
    private ConfirmationService confirmationService;

    @Autowired
    private UserRepository users;

    @Test
    void primaryMatchingCreatesPairsOnce() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(25)), EventStatus.ACTIVE);
        List<User> createdUsers = createParticipants(event, 4);

        PairingResult first = pairingService.runPrimaryMatching(event.getId());

        assertThat(first.createdPairs()).hasSize(2);
        assertThat(first.unmatchedParticipants()).isZero();
        assertThat(pairs.findByEventIdAndStatusIn(event.getId(), activeStatuses())).hasSize(2);
        assertThat(this.participants.findByEventIdAndStatus(event.getId(), ParticipantStatus.MATCHED))
                .hasSize(4);
        first.createdPairs().forEach(pair ->
                assertThat(confirmations.findByPairId(pair.getId())).hasSize(2));
        assertThat(createdUsers).hasSize(4);

        PairingResult repeated = pairingService.runPrimaryMatching(event.getId());

        assertThat(repeated.createdPairs()).hasSize(2);
        assertThat(pairs.findByEventIdAndStatusIn(event.getId(), activeStatuses())).hasSize(2);
    }

    @Test
    void pairIsConfirmedOnlyAfterBothParticipantsAgree() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(25)), EventStatus.ACTIVE);
        createParticipants(event, 2);
        Pair pair = pairingService.runPrimaryMatching(event.getId()).createdPairs().getFirst();

        ConfirmationOutcome first = confirmationService.confirm(pair.getUser1Id(), pair.getId());

        assertThat(first.confirmed()).isFalse();
        assertThat(pair.getStatus()).isEqualTo(PairStatus.PENDING);

        ConfirmationOutcome second = confirmationService.confirm(pair.getUser2Id(), pair.getId());

        assertThat(second.confirmed()).isTrue();
        assertThat(pair.getStatus()).isEqualTo(PairStatus.CONFIRMED);
        assertThat(participants.findByEventIdAndStatus(event.getId(), ParticipantStatus.CONFIRMED))
                .hasSize(2);
        assertThat(confirmationService.confirm(pair.getUser1Id(), pair.getId()).confirmed()).isTrue();
        assertThatThrownBy(() -> confirmationService.decline(pair.getUser1Id(), pair.getId()))
                .isInstanceOf(ConfirmedPairImmutableException.class);
    }

    @Test
    void declineDissolvesPairCreatesRestrictionAndRematches() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(25)), EventStatus.ACTIVE);
        createParticipants(event, 5);

        PairingResult initial = pairingService.runPrimaryMatching(event.getId());
        assertThat(initial.createdPairs()).hasSize(2);
        assertThat(initial.unmatchedParticipants()).isEqualTo(1);

        Pair declined = initial.createdPairs().getFirst();
        long firstUserId = declined.getUser1Id();
        long secondUserId = declined.getUser2Id();

        ConfirmationOutcome outcome = confirmationService.decline(firstUserId, declined.getId());

        assertThat(declined.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(declined.getDissolutionReason()).isEqualTo(DissolutionReason.DECLINED);
        assertThat(restrictions.existsByEventIdAndUserLowIdAndUserHighId(
                event.getId(), Math.min(firstUserId, secondUserId), Math.max(firstUserId, secondUserId)))
                .isTrue();
        assertThat(outcome.rematchedPairs()).hasSize(1);

        Pair rematched = outcome.rematchedPairs().getFirst();
        assertThat(rematched.involves(firstUserId) && rematched.involves(secondUserId)).isFalse();
        assertThat(participants.findByEventIdAndStatus(event.getId(), ParticipantStatus.REGISTERED))
                .hasSize(1);
        assertThat(pairs.findByEventIdAndStatusIn(event.getId(), activeStatuses())).hasSize(2);
    }

    @Test
    void deadlineDissolvesPendingPairsAndAssignsPriority() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(49)), EventStatus.ACTIVE);
        List<User> users = createParticipants(event, 3);

        Pair pending = pairs.save(Pair.pending(
                event.getId(), users.get(0).getId(), users.get(1).getId(), now));
        confirmations.save(PairConfirmation.pending(pending.getId(), users.get(0).getId()));
        confirmations.save(PairConfirmation.pending(pending.getId(), users.get(1).getId()));
        participant(event, users.get(0)).markMatched(now);
        participant(event, users.get(1)).markMatched(now);

        ConfirmationWindowResult result = confirmationService.closeConfirmationWindow(event.getId());

        assertThat(result.dissolvedPairs()).isEqualTo(1);
        assertThat(result.participantsWithoutPair()).isEqualTo(3);
        assertThat(pending.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(pending.getDissolutionReason()).isEqualTo(DissolutionReason.TIMEOUT);

        for (User user : users) {
            EventParticipant participant = participant(event, user);
            assertThat(participant.getStatus()).isEqualTo(ParticipantStatus.WITHOUT_PAIR);
            assertThat(participant.isPriority()).isTrue();
        }
        assertThat(executions.existsByEventIdAndStage(event.getId(), EventTask.CONFIRMATION_CLOSED))
                .isTrue();
        assertThat(confirmationService.closeConfirmationWindow(event.getId()).dissolvedPairs()).isZero();
    }

    @Test
    void refusesResponseAfterConfirmationDeadline() {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(49)), EventStatus.ACTIVE);
        List<User> users = createParticipants(event, 2);
        Pair pair = pairs.save(Pair.pending(
                event.getId(), users.get(0).getId(), users.get(1).getId(), now));

        assertThatThrownBy(() -> confirmationService.decline(users.get(0).getId(), pair.getId()))
                .isInstanceOf(ConfirmationClosedException.class);
        assertThat(pair.getStatus()).isEqualTo(PairStatus.PENDING);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentConfirmationsProduceSingleConfirmedPair() throws Exception {
        Instant now = Instant.now();
        GameEvent event = createEvent(now.minus(Duration.ofHours(25)), EventStatus.ACTIVE);
        List<User> users = createParticipants(event, 2);
        Pair pair = pairingService.runPrimaryMatching(event.getId()).createdPairs().getFirst();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> firstAction = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                confirmationService.confirm(users.get(0).getId(), pair.getId());
                return null;
            };
            Callable<Void> secondAction = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                confirmationService.confirm(users.get(1).getId(), pair.getId());
                return null;
            };
            Future<Void> first = executor.submit(firstAction);
            Future<Void> second = executor.submit(secondAction);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        Pair reloaded = pairs.findById(pair.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(PairStatus.CONFIRMED);
        assertThat(confirmations.findByPairId(pair.getId()))
                .extracting(PairConfirmation::getStatus)
                .containsOnly(ConfirmationStatus.ACCEPTED);
        assertThat(participants.findByEventIdAndStatus(event.getId(), ParticipantStatus.CONFIRMED))
                .hasSize(2);
    }

    private GameEvent createEvent(Instant startAt, EventStatus status) {
        Instant now = Instant.now();
        GameEvent event = GameEvent.schedule(EventTimeline.startingAt(startAt), "UTC", status, now);
        return events.save(event);
    }

    private List<User> createParticipants(GameEvent event, int count) {
        Instant now = Instant.now();
        List<User> created = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            User user = users.save(new User(
                    TELEGRAM_IDS.incrementAndGet(), "conf-" + TELEGRAM_IDS.get(), "First", "Last", now));
            participants.save(new EventParticipant(event, user, null, now));
            created.add(user);
        }
        return created;
    }

    private EventParticipant participant(GameEvent event, User user) {
        return participants.findByEventIdAndUserId(event.getId(), user.getId()).orElseThrow();
    }

    private static List<PairStatus> activeStatuses() {
        return List.of(PairStatus.PENDING, PairStatus.CONFIRMED);
    }
}
