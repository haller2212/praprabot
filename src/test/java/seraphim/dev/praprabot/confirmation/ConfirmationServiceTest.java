package seraphim.dev.praprabot.confirmation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import seraphim.dev.praprabot.common.exception.ConfirmationClosedException;
import seraphim.dev.praprabot.common.exception.ConfirmedPairImmutableException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStageExecution;
import seraphim.dev.praprabot.event.EventStageExecutionRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.ConfirmationStatus;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConfirmationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T20:00:00Z");

    @Mock
    private EventRepository events;
    @Mock
    private EventParticipantRepository participants;
    @Mock
    private PairRepository pairs;
    @Mock
    private PairConfirmationRepository confirmations;
    @Mock
    private NotificationService notificationService;
    @Mock
    private EventStageExecutionRepository executions;

    @Test
    void oneAcceptanceKeepsPairPending() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        Pair pair = pair();
        PairConfirmation mine = PairConfirmation.pending(100L, 1L);
        PairConfirmation partner = PairConfirmation.pending(100L, 2L);
        stubLock(pair, event);
        when(confirmations.findByPairIdAndParticipantId(100L, 1L)).thenReturn(Optional.of(mine));
        when(confirmations.findByPairId(100L)).thenReturn(List.of(mine, partner));

        ConfirmationOutcome outcome = service(NOW).confirm(1L, 100L);

        assertThat(outcome.confirmed()).isFalse();
        assertThat(mine.getStatus()).isEqualTo(ConfirmationStatus.ACCEPTED);
        assertThat(pair.getStatus()).isEqualTo(PairStatus.PENDING);
    }

    @Test
    void secondAcceptanceConfirmsPairForBoth() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        Pair pair = pair();
        PairConfirmation mine = PairConfirmation.pending(100L, 1L);
        mine.accept(NOW.minus(Duration.ofMinutes(5)));
        PairConfirmation partner = PairConfirmation.pending(100L, 2L);
        EventParticipant first = registration(event, 1L);
        EventParticipant second = registration(event, 2L);

        stubLock(pair, event);
        when(confirmations.findByPairIdAndParticipantId(100L, 2L)).thenReturn(Optional.of(partner));
        when(confirmations.findByPairId(100L)).thenReturn(List.of(mine, partner));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(first));
        when(participants.findByEventIdAndParticipantId(10L, 2L)).thenReturn(Optional.of(second));

        ConfirmationOutcome outcome = service(NOW).confirm(2L, 100L);

        assertThat(outcome.confirmed()).isTrue();
        assertThat(pair.getStatus()).isEqualTo(PairStatus.CONFIRMED);
        assertThat(first.getStatus()).isEqualTo(ParticipantStatus.CONFIRMED);
        assertThat(second.getStatus()).isEqualTo(ParticipantStatus.CONFIRMED);
        verify(notificationService).pairConfirmed(pair);
    }

    @Test
    void declineDissolvesPairAndRematches() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        Pair pair = pair();
        PairConfirmation mine = PairConfirmation.pending(100L, 1L);
        EventParticipant first = registration(event, 1L);
        EventParticipant second = registration(event, 2L);

        stubLock(pair, event);
        when(confirmations.findByPairIdAndParticipantId(100L, 1L)).thenReturn(Optional.of(mine));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(first));
        when(participants.findByEventIdAndParticipantId(10L, 2L)).thenReturn(Optional.of(second));
        
        ConfirmationOutcome outcome = service(NOW).decline(1L, 100L);

        assertThat(outcome.confirmed()).isFalse();
        assertThat(pair.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(pair.getDissolutionReason()).isEqualTo(DissolutionReason.DECLINED);
        assertThat(mine.getStatus()).isEqualTo(ConfirmationStatus.DECLINED);
        assertThat(first.getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(second.getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(second.getTemporaryPriority()).isEqualTo(1);
        verify(notificationService).pairDeclined(pair, 1L);
            }

    @Test
    void refusesResponseAfterDeadline() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(49)));
        Pair pair = pair();
        PairConfirmation mine = PairConfirmation.pending(100L, 1L);
        stubLock(pair, event);
        when(confirmations.findByPairIdAndParticipantId(100L, 1L)).thenReturn(Optional.of(mine));

        assertThatThrownBy(() -> service(NOW).decline(1L, 100L))
                .isInstanceOf(ConfirmationClosedException.class);
        assertThat(pair.getStatus()).isEqualTo(PairStatus.PENDING);
    }

    @Test
    void refusesDeclineOfConfirmedPair() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        Pair pair = pair();
        pair.confirm(NOW.minus(Duration.ofMinutes(10)));
        PairConfirmation mine = PairConfirmation.pending(100L, 1L);
        mine.accept(NOW.minus(Duration.ofMinutes(10)));
        stubLock(pair, event);
        when(confirmations.findByPairIdAndParticipantId(100L, 1L)).thenReturn(Optional.of(mine));

        assertThatThrownBy(() -> service(NOW).decline(1L, 100L))
                .isInstanceOf(ConfirmedPairImmutableException.class);
    }

    @Test
    void closeWindowDissolvesPendingPairsAndIncreasesWaitingPriority() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(49)));
        Pair pair = pair();
        EventParticipant first = registration(event, 1L);
        EventParticipant second = registration(event, 2L);
        EventParticipant unmatched = registration(event, 3L);
        first.markMatched(NOW.minus(Duration.ofHours(20)));
        second.markMatched(NOW.minus(Duration.ofHours(20)));

        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(executions.existsByEventIdAndStage(10L, EventTask.CONFIRMATION_CLOSED)).thenReturn(false);
        when(pairs.findByEventIdAndStatusIn(10L, List.of(PairStatus.PENDING))).thenReturn(List.of(pair));
        when(pairs.findByEventIdAndStatusIn(10L, List.of(PairStatus.CONFIRMED))).thenReturn(List.of());
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(first));
        when(participants.findByEventIdAndParticipantId(10L, 2L)).thenReturn(Optional.of(second));
        when(participants.findByEventIdAndStatus(10L, ParticipantStatus.REGISTERED))
                .thenReturn(List.of(unmatched));
        when(participants.findByEventIdAndStatusIn(any(), any())).thenReturn(List.of(first, second, unmatched));
        when(executions.save(any(EventStageExecution.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ConfirmationWindowResult result = service(NOW).closeConfirmationWindow(10L);

        assertThat(result.dissolvedPairs()).isEqualTo(1);
        assertThat(result.participantsWithoutPair()).isEqualTo(3);
        assertThat(pair.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(pair.getDissolutionReason()).isEqualTo(DissolutionReason.TIMEOUT);
        assertThat(first.getStatus()).isEqualTo(ParticipantStatus.WITHOUT_PAIR);
        assertThat(second.getStatus()).isEqualTo(ParticipantStatus.WITHOUT_PAIR);
        assertThat(unmatched.getStatus()).isEqualTo(ParticipantStatus.WITHOUT_PAIR);
        assertThat(first.getParticipant().getWaitingPriority()).isGreaterThan(0);
        assertThat(unmatched.getParticipant().getWaitingPriority()).isGreaterThan(0);
        verify(executions).save(any(EventStageExecution.class));
    }

    @Test
    void closeWindowIsIdempotent() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(49)));
        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(executions.existsByEventIdAndStage(10L, EventTask.CONFIRMATION_CLOSED)).thenReturn(true);

        ConfirmationWindowResult result = service(NOW).closeConfirmationWindow(10L);

        assertThat(result.dissolvedPairs()).isZero();
        assertThat(result.participantsWithoutPair()).isZero();
        verify(executions, never()).save(any());
    }

    private ConfirmationService service(Instant now) {
        return new ConfirmationService(events, participants, pairs, confirmations,
                notificationService, executions, Clock.fixed(now, ZoneOffset.UTC));
    }

    private void stubLock(Pair pair, GameEvent event) {
        when(pairs.findById(100L)).thenReturn(Optional.of(pair));
        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(pairs.findByIdForUpdate(100L)).thenReturn(Optional.of(pair));
    }

    private static Pair pair() {
        Pair pair = Pair.pending(10L, 1L, 2L, NOW.minus(Duration.ofHours(20)));
        ReflectionTestUtils.setField(pair, "id", 100L);
        return pair;
    }

    private static GameEvent event(long id, Instant startAt) {
        GameEvent event = GameEvent.schedule(
                EventTimeline.startingAt(startAt), "UTC", EventStatus.ACTIVE, NOW);
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }

    private static EventParticipant registration(GameEvent event, long participantId) {
        Participant participant = new Participant("Last" + participantId, "First" + participantId,
                null, null, "contact", false, null, null, NOW);
        ReflectionTestUtils.setField(participant, "id", participantId);
        return new EventParticipant(event, participant, NOW);
    }
}
