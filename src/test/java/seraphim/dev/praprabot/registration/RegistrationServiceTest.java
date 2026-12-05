package seraphim.dev.praprabot.registration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.exception.RegistrationClosedException;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegistrationServiceTest {

    private static final Instant START = Instant.parse("2026-12-10T18:00:00Z");
    private static final Instant NOW = START.minus(Duration.ofHours(1));

    @Mock
    private EventService eventService;

    @Mock
    private EventParticipantRepository participants;

    private RegistrationService service;
    private GameEvent event;
    private User user;

    @BeforeEach
    void setUp() {
        service = new RegistrationService(eventService, participants, Clock.fixed(NOW, ZoneOffset.UTC));
        event = event(10L, START);
        user = user(1L);
    }

    @Test
    void registersNewParticipant() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.empty());
        when(eventService.findPreviousEvent(event)).thenReturn(Optional.empty());
        when(participants.save(any(EventParticipant.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RegistrationResult result = service.register(user);

        assertThat(result.changed()).isTrue();
        assertThat(result.event()).isSameAs(event);
        assertThat(result.participant().getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(result.participant().isPriority()).isFalse();
        assertThat(result.participant().getCreatedAt()).isEqualTo(NOW);
        assertThat(result.participant().getUser()).isSameAs(user);
    }

    @Test
    void repeatedRegistrationIsIdempotent() {
        EventParticipant existing = new EventParticipant(event, user, null, NOW.minus(Duration.ofDays(1)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.register(user);

        assertThat(result.changed()).isFalse();
        assertThat(result.participant()).isSameAs(existing);
        verify(participants, never()).save(any());
    }

    @Test
    void reRegistersAfterCancellation() {
        EventParticipant existing = new EventParticipant(event, user, null, NOW.minus(Duration.ofDays(1)));
        existing.cancel(NOW.minus(Duration.ofHours(2)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.register(user);

        assertThat(result.changed()).isTrue();
        assertThat(existing.getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
    }

    @Test
    void carriesPriorityFromPreviousEvent() {
        GameEvent previous = event(9L, START.minus(Duration.ofDays(14)));
        EventParticipant previousParticipant =
                new EventParticipant(previous, user, PrioritySource.WITHOUT_PAIR_AT_DEADLINE,
                        NOW.minus(Duration.ofDays(10)));
        previousParticipant.markWithoutPair(NOW.minus(Duration.ofDays(10)));

        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.empty());
        when(eventService.findPreviousEvent(event)).thenReturn(Optional.of(previous));
        when(participants.findByEventIdAndUserId(9L, 1L)).thenReturn(Optional.of(previousParticipant));
        when(participants.save(any(EventParticipant.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.register(user);

        ArgumentCaptor<EventParticipant> captor = ArgumentCaptor.forClass(EventParticipant.class);
        verify(participants).save(captor.capture());
        assertThat(captor.getValue().isPriority()).isTrue();
        assertThat(captor.getValue().getPrioritySource()).isEqualTo(PrioritySource.WITHOUT_PAIR_AT_DEADLINE);
    }

    @Test
    void doesNotCarryPriorityWhenPreviousPairWasConfirmed() {
        GameEvent previous = event(9L, START.minus(Duration.ofDays(14)));
        EventParticipant previousParticipant =
                new EventParticipant(previous, user, PrioritySource.WITHOUT_PAIR_AT_DEADLINE,
                        NOW.minus(Duration.ofDays(10)));
        previousParticipant.markConfirmed(NOW.minus(Duration.ofDays(9)));

        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.empty());
        when(eventService.findPreviousEvent(event)).thenReturn(Optional.of(previous));
        when(participants.findByEventIdAndUserId(9L, 1L)).thenReturn(Optional.of(previousParticipant));
        when(participants.save(any(EventParticipant.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.register(user);

        ArgumentCaptor<EventParticipant> captor = ArgumentCaptor.forClass(EventParticipant.class);
        verify(participants).save(captor.capture());
        assertThat(captor.getValue().isPriority()).isFalse();
    }

    @Test
    void rejectsRegistrationWhenNoEventIsOpen() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.register(user))
                .isInstanceOf(RegistrationClosedException.class);
        verify(participants, never()).save(any());
    }

    @Test
    void cancelsRegistrationAndDropsPriority() {
        EventParticipant existing = new EventParticipant(
                event, user, PrioritySource.WITHOUT_PAIR_AT_DEADLINE, NOW.minus(Duration.ofDays(1)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.cancel(user);

        assertThat(result.changed()).isTrue();
        assertThat(existing.getStatus()).isEqualTo(ParticipantStatus.CANCELLED);
        assertThat(existing.isPriority()).isFalse();
    }

    @Test
    void repeatedCancellationIsIdempotent() {
        EventParticipant existing = new EventParticipant(event, user, null, NOW.minus(Duration.ofDays(1)));
        existing.cancel(NOW.minus(Duration.ofHours(2)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.cancel(user);

        assertThat(result.changed()).isFalse();
    }

    @Test
    void rejectsCancellationWhenNotRegistered() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndUserId(10L, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(user))
                .isInstanceOf(NotRegisteredException.class);
    }

    @Test
    void rejectsCancellationAfterRegistrationClosed() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(user))
                .isInstanceOf(RegistrationClosedException.class);
    }

    @Test
    void listsOnlyActiveParticipantsWithDisplayNames() {
        EventParticipant participant = new EventParticipant(event, user, null, NOW.minus(Duration.ofDays(1)));
        when(participants.findWithUserByEventIdAndStatusIn(eq(10L), anyCollection()))
                .thenReturn(List.of(participant));

        List<ParticipantView> result = service.listParticipants(event);

        assertThat(result).containsExactly(new ParticipantView(1L, "@user1", "user1"));
    }

    private static GameEvent event(long id, Instant startAt) {
        GameEvent event = GameEvent.schedule(EventTimeline.startingAt(startAt), "UTC", EventStatus.SCHEDULED, NOW);
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }

    private static User user(long id) {
        User user = new User(1000L + id, "user" + id, "First", "Last", NOW);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
