package seraphim.dev.praprabot.event;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.EventNotActiveException;
import seraphim.dev.praprabot.common.exception.EventNotFoundException;
import seraphim.dev.praprabot.common.time.EventTimeline;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository events;
    private final Clock clock;

    /**
     * Событие, на которое сейчас открыта регистрация: registration_open_at <= now < start_at.
     */
    @Transactional(readOnly = true)
    public Optional<GameEvent> findRegistrationOpenEvent() {
        Instant now = clock.instant();
        return events.findFirstByRegistrationOpenAtLessThanEqualAndStartAtAfterAndStatusNotOrderByStartAtAsc(
                now, now.plus(EventTimeline.PREPARATION_LEAD), EventStatus.CANCELLED);
    }

    /**
     * Событие, для которого сейчас открыты персональные списки и предпочтения.
     * Может отличаться от текущего активного события в пятницу вечером.
     */
    @Transactional(readOnly = true)
    public Optional<GameEvent> findPreferencesEvent() {
        Instant now = clock.instant();
        return events.findFirstByStartAtLessThanEqualAndStartAtGreaterThanAndStatusNotOrderByStartAtDesc(
                now.plus(EventTimeline.PREPARATION_LEAD),
                now.minus(EventTimeline.PREFERENCES_WINDOW),
                EventStatus.CANCELLED);
    }

    /**
     * Текущее (уже начавшееся и не завершённое) событие.
     */
    @Transactional(readOnly = true)
    public Optional<GameEvent> findCurrentEvent() {
        Instant now = clock.instant();
        return events.findFirstByStartAtLessThanEqualAndEndAtGreaterThanAndStatusNotOrderByStartAtDesc(
                now, now, EventStatus.CANCELLED);
    }

    @Transactional(readOnly = true)
    public GameEvent requireCurrentEvent() {
        return findCurrentEvent().orElseThrow(EventNotActiveException::new);
    }

    @Transactional(readOnly = true)
    public GameEvent requireById(long eventId) {
        return events.findById(eventId).orElseThrow(() -> new EventNotFoundException(eventId));
    }

    /**
     * Предыдущее событие относительно переданного (старт ровно на 14 суток раньше).
     */
    @Transactional(readOnly = true)
    public Optional<GameEvent> findPreviousEvent(GameEvent event) {
        return events.findByStartAt(event.getStartAt().minus(EventTimeline.EVENT_DURATION));
    }

    @Transactional(readOnly = true)
    public List<GameEvent> findAll() {
        return events.findAll();
    }
}
