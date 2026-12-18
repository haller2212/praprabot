package seraphim.dev.praprabot.matching;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.MatchingNotAllowedException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStageExecution;
import seraphim.dev.praprabot.event.EventStageExecutionRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.participant.Participant;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PairingServiceTest {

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
    private EventStageExecutionRepository executions;
    @Mock
    private MatchingService matchingService;
    @Mock
    private NotificationService notificationService;

    private GameProperties properties;
    private PairingService service;

    @BeforeEach
    void setUp() {
        properties = new GameProperties();
        properties.setTimezone("UTC");
        service = new PairingService(events, participants, pairs, confirmations, executions,
                matchingService, notificationService, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void doesNotRunPrimaryMatchingEarlyWhenDisabled() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(1)));
        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(executions.existsByEventIdAndStage(10L, EventTask.PREFERENCES_CLOSED)).thenReturn(false);
        when(pairs.findByEventIdAndStatusIn(eq(10L), anyList())).thenReturn(List.of());

        assertThatThrownBy(() -> service.runPrimaryMatching(10L))
                .isInstanceOf(MatchingNotAllowedException.class)
                .hasMessageContaining("предпочтения");
        verifyNoInteractions(matchingService);
    }

    @Test
    void runsEarlyWhenAllParticipantsSubmittedPreferences() {
        properties.setEarlyMatchingEnabled(true);
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(1)));
        EventParticipant participant = new EventParticipant(event, participant(1L), NOW.minus(Duration.ofHours(2)));
        participant.markPreferencesSubmitted(NOW.minus(Duration.ofHours(1)));

        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(executions.existsByEventIdAndStage(10L, EventTask.PREFERENCES_CLOSED)).thenReturn(false);
        when(pairs.findByEventIdAndStatusIn(eq(10L), anyList())).thenReturn(List.of());
        when(participants.findByEventIdAndStatus(10L, ParticipantStatus.REGISTERED))
                .thenReturn(List.of(participant));
        when(matchingService.computeForEvent(event)).thenReturn(
                new MatchingResult(List.of(), List.of(1L), new MatchingScore(0, 0, 0, 0)));
        when(executions.save(any(EventStageExecution.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        PairingResult result = service.runPrimaryMatching(10L);

        assertThat(result.createdPairs()).isEmpty();
        assertThat(result.unmatchedParticipants()).isEqualTo(1);
        ArgumentCaptor<EventStageExecution> captor = ArgumentCaptor.forClass(EventStageExecution.class);
        verify(executions).save(captor.capture());
        assertThat(captor.getValue().getStage()).isEqualTo(EventTask.PREFERENCES_CLOSED);
    }

    @Test
    void returnsExistingPairsInsteadOfCreatingDuplicates() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        Pair existing = Pair.pending(10L, 1L, 2L, NOW.minus(Duration.ofHours(1)));

        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(executions.existsByEventIdAndStage(10L, EventTask.PREFERENCES_CLOSED)).thenReturn(true);
        when(pairs.findByEventIdAndStatusIn(10L, List.of(PairStatus.PENDING, PairStatus.CONFIRMED)))
                .thenReturn(List.of(existing));
        when(participants.countByEventIdAndStatus(10L, ParticipantStatus.REGISTERED)).thenReturn(0L);

        PairingResult result = service.runPrimaryMatching(10L);

        assertThat(result.createdPairs()).containsExactly(existing);
        verifyNoInteractions(matchingService);
        verify(pairs, never()).save(any());
    }

    @Test
    void refusesToRunAfterMatchingDeadline() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(49)));
        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(executions.existsByEventIdAndStage(10L, EventTask.PREFERENCES_CLOSED)).thenReturn(false);
        when(pairs.findByEventIdAndStatusIn(eq(10L), anyList())).thenReturn(List.of());

        assertThatThrownBy(() -> service.runPrimaryMatching(10L))
                .isInstanceOf(MatchingNotAllowedException.class)
                .hasMessageContaining("закрыто");
        verifyNoInteractions(matchingService);
    }

    @Test
    void persistsPairsAndConfirmations() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        EventParticipant first = new EventParticipant(event, participant(1L), NOW.minus(Duration.ofHours(25)));
        EventParticipant second = new EventParticipant(event, participant(2L), NOW.minus(Duration.ofHours(25)));

        when(events.findByIdForUpdate(10L)).thenReturn(Optional.of(event));
        when(executions.existsByEventIdAndStage(10L, EventTask.PREFERENCES_CLOSED)).thenReturn(false);
        when(pairs.findByEventIdAndStatusIn(eq(10L), anyList())).thenReturn(List.of());
        when(matchingService.computeForEvent(event)).thenReturn(new MatchingResult(
                List.of(new MatchingEdge(1L, 2L)), List.of(), new MatchingScore(1, 0, 0, 0)));
        when(participants.findWithParticipantByEventIdAndStatusIn(10L, List.of(ParticipantStatus.REGISTERED)))
                .thenReturn(List.of(first, second));
        when(pairs.save(any(Pair.class))).thenAnswer(invocation -> {
            Pair pair = invocation.getArgument(0);
            ReflectionTestUtils.setField(pair, "id", 100L);
            return pair;
        });
        when(confirmations.save(any(PairConfirmation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(executions.save(any(EventStageExecution.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        PairingResult result = service.runPrimaryMatching(10L);

        assertThat(result.createdPairs()).hasSize(1);
        assertThat(first.getStatus()).isEqualTo(ParticipantStatus.MATCHED);
        assertThat(second.getStatus()).isEqualTo(ParticipantStatus.MATCHED);
        verify(confirmations, times(2)).save(any(PairConfirmation.class));
        verify(executions).save(any(EventStageExecution.class));
    }

    private static GameEvent event(long id, Instant startAt) {
        GameEvent event = GameEvent.schedule(
                EventTimeline.startingAt(startAt), "UTC", EventStatus.ACTIVE, NOW);
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }

    private static Participant participant(long id) {
        Participant participant = new Participant("Last", "First", null, null, "contact", false, null, null, NOW);
        ReflectionTestUtils.setField(participant, "id", id);
        return participant;
    }
}
