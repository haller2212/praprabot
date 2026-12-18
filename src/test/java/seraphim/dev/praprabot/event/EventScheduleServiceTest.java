package seraphim.dev.praprabot.event;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.ScheduleConfigurationException;
import seraphim.dev.praprabot.common.time.EventTimeline;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EventScheduleServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant FIRST_START = Instant.parse("2026-12-10T18:00:00Z");

    @Mock
    private EventRepository events;

    private GameProperties properties;
    private EventScheduleService service;

    @BeforeEach
    void setUp() {
        properties = new GameProperties();
        properties.setTimezone("UTC");
        properties.setFirstEventStart(FIRST_START.toString());
        service = new EventScheduleService(events, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createsFirstEventWhenDatabaseIsEmpty() {
        AtomicReference<GameEvent> saved = new AtomicReference<>();
        when(events.count()).thenReturn(0L);
        when(events.save(any(GameEvent.class))).thenAnswer(invocation -> {
            GameEvent event = invocation.getArgument(0);
            saved.set(event);
            return event;
        });
        when(events.findFirstByOrderByStartAtDesc())
                .thenAnswer(invocation -> Optional.ofNullable(saved.get()));
        when(events.findByStatusIn(any())).thenReturn(List.of());

        service.ensureSchedule();

        GameEvent event = saved.get();
        assertThat(event).isNotNull();
        assertThat(event.getStartAt()).isEqualTo(FIRST_START);
        assertThat(event.getEndAt()).isEqualTo(FIRST_START.plus(Duration.ofDays(14)));
        assertThat(event.getRegistrationOpenAt()).isEqualTo(FIRST_START.minus(Duration.ofDays(7).plusHours(4)));
        assertThat(event.getStatus()).isEqualTo(EventStatus.SCHEDULED);
        assertThat(event.getTimezone()).isEqualTo("UTC");
        assertThat(event.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void failsWhenFirstEventStartIsMissing() {
        properties.setFirstEventStart(null);
        when(events.count()).thenReturn(0L);

        assertThatThrownBy(() -> service.ensureSchedule())
                .isInstanceOf(ScheduleConfigurationException.class)
                .hasMessageContaining("first-event-start");
    }

    @Test
    void createsNextEventImmediatelyWhenCurrentEventStarts() {
        GameEvent active = GameEvent.schedule(
                EventTimeline.startingAt(NOW.minus(Duration.ofDays(4))), "UTC", EventStatus.ACTIVE, NOW);
        when(events.count()).thenReturn(1L);
        when(events.findFirstByOrderByStartAtDesc()).thenReturn(Optional.of(active));
        when(events.save(any(GameEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(events.findByStatusIn(any())).thenReturn(List.of());

        service.ensureSchedule();

        ArgumentCaptor<GameEvent> captor = ArgumentCaptor.forClass(GameEvent.class);
        verify(events).save(captor.capture());
        assertThat(captor.getValue().getStartAt()).isEqualTo(active.getEndAt());
    }

    @Test
    void backfillsMissedEventsUntilFuture() {
        GameEvent old = GameEvent.schedule(
                EventTimeline.startingAt(Instant.parse("2026-11-01T00:00:00Z")),
                "UTC", EventStatus.FINISHED, NOW);
        when(events.count()).thenReturn(1L);
        when(events.findFirstByOrderByStartAtDesc()).thenReturn(Optional.of(old));
        when(events.save(any(GameEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(events.findByStatusIn(any())).thenReturn(List.of());

        service.ensureSchedule();

        ArgumentCaptor<GameEvent> captor = ArgumentCaptor.forClass(GameEvent.class);
        verify(events, times(3)).save(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(GameEvent::getStartAt)
                .containsExactly(
                        Instant.parse("2026-11-15T00:00:00Z"),
                        Instant.parse("2026-11-29T00:00:00Z"),
                        Instant.parse("2026-12-13T00:00:00Z"));
    }

    @Test
    void syncsEventStatusWhenEventHasStarted() {
        GameEvent upcoming = GameEvent.schedule(
                EventTimeline.startingAt(NOW.plus(Duration.ofDays(5))), "UTC", EventStatus.SCHEDULED, NOW);
        GameEvent started = GameEvent.schedule(
                EventTimeline.startingAt(NOW.minus(Duration.ofHours(1))), "UTC", EventStatus.SCHEDULED, NOW);
        when(events.count()).thenReturn(1L);
        when(events.findFirstByOrderByStartAtDesc()).thenReturn(Optional.of(upcoming));
        when(events.findByStatusIn(any())).thenReturn(List.of(started));

        service.ensureSchedule();

        assertThat(started.getStatus()).isEqualTo(EventStatus.ACTIVE);
    }

    @Test
    void marksExpiredEventFinished() {
        GameEvent upcoming = GameEvent.schedule(
                EventTimeline.startingAt(NOW.plus(Duration.ofDays(5))), "UTC", EventStatus.SCHEDULED, NOW);
        GameEvent expired = GameEvent.schedule(
                EventTimeline.startingAt(NOW.minus(Duration.ofDays(20))), "UTC", EventStatus.ACTIVE, NOW);
        when(events.count()).thenReturn(1L);
        when(events.findFirstByOrderByStartAtDesc()).thenReturn(Optional.of(upcoming));
        when(events.findByStatusIn(any())).thenReturn(List.of(expired));

        service.ensureSchedule();

        assertThat(expired.getStatus()).isEqualTo(EventStatus.FINISHED);
    }
}
