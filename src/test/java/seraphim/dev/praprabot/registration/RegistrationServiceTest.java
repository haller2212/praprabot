package seraphim.dev.praprabot.registration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.exception.RegistrationClosedException;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;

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
    private static final Instant NOW = START.minus(Duration.ofHours(5));

    @Mock
    private EventService eventService;
    @Mock
    private EventParticipantRepository participants;
    @Mock
    private ParticipantRepository participantRepository;

    private RegistrationService service;
    private GameEvent event;
    private Participant participant;

    @BeforeEach
    void setUp() {
        service = new RegistrationService(eventService, participants, participantRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
        event = event(10L, START);
        participant = participant(1L);
    }

    @Test
    void registersNewParticipant() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.empty());
        when(participants.save(any(EventParticipant.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RegistrationResult result = service.register(participant);

        assertThat(result.changed()).isTrue();
        assertThat(result.event()).isSameAs(event);
        assertThat(result.participant().getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(result.participant().getCreatedAt()).isEqualTo(NOW);
        assertThat(result.participant().getParticipant()).isSameAs(participant);
    }

    @Test
    void repeatedRegistrationIsIdempotent() {
        EventParticipant existing = new EventParticipant(event, participant, NOW.minus(Duration.ofDays(1)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.register(participant);

        assertThat(result.changed()).isFalse();
        assertThat(result.participant()).isSameAs(existing);
        verify(participants, never()).save(any());
    }

    @Test
    void reRegistersAfterCancellation() {
        EventParticipant existing = new EventParticipant(event, participant, NOW.minus(Duration.ofDays(1)));
        existing.cancel(NOW.minus(Duration.ofHours(2)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.register(participant);

        assertThat(result.changed()).isTrue();
        assertThat(existing.getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
    }

    @Test
    void rejectsRegistrationWhenNoEventIsOpen() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.register(participant))
                .isInstanceOf(RegistrationClosedException.class);
        verify(participants, never()).save(any());
    }

    @Test
    void cancelsRegistration() {
        EventParticipant existing = new EventParticipant(event, participant, NOW.minus(Duration.ofDays(1)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.cancel(participant);

        assertThat(result.changed()).isTrue();
        assertThat(existing.getStatus()).isEqualTo(ParticipantStatus.CANCELLED);
    }

    @Test
    void repeatedCancellationIsIdempotent() {
        EventParticipant existing = new EventParticipant(event, participant, NOW.minus(Duration.ofDays(1)));
        existing.cancel(NOW.minus(Duration.ofHours(2)));
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(existing));

        RegistrationResult result = service.cancel(participant);

        assertThat(result.changed()).isFalse();
    }

    @Test
    void rejectsCancellationWhenNotRegistered() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(participant))
                .isInstanceOf(NotRegisteredException.class);
    }

    @Test
    void rejectsCancellationAfterRegistrationClosed() {
        when(eventService.findRegistrationOpenEvent()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(participant))
                .isInstanceOf(RegistrationClosedException.class);
    }

    @Test
    void listsOnlyActiveParticipantsWithNames() {
        EventParticipant registration = new EventParticipant(event, participant, NOW.minus(Duration.ofDays(1)));
        when(participants.findWithParticipantByEventIdAndStatusIn(eq(10L), anyCollection()))
                .thenReturn(List.of(registration));

        List<ParticipantView> result = service.listParticipants(event);

        assertThat(result).containsExactly(new ParticipantView(1L, "First Last", null));
    }

    private static GameEvent event(long id, Instant startAt) {
        GameEvent event = GameEvent.schedule(EventTimeline.startingAt(startAt), "UTC", EventStatus.SCHEDULED, NOW);
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }

    private static Participant participant(long id) {
        Participant participant = new Participant("Last", "First", null, null, "contact", false, null, null, NOW);
        ReflectionTestUtils.setField(participant, "id", id);
        return participant;
    }
}
