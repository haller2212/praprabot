package seraphim.dev.praprabot.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.ScheduleConfigurationException;
import seraphim.dev.praprabot.common.time.EventStage;
import seraphim.dev.praprabot.common.time.EventTimeline;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Поддерживает календарь событий: первое событие из конфигурации и цепочка
 * следующих (каждое начинается ровно в момент окончания предыдущего).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventScheduleService {

    static final int MAX_EVENTS_PER_SYNC = 500;

    private final EventRepository events;
    private final GameProperties properties;
    private final Clock clock;

    /**
     * Идемпотентно создаёт недостающие события и синхронизирует их крупный статус.
     */
    @Transactional
    public void ensureSchedule() {
        Instant now = clock.instant();

        if (events.count() == 0) {
            Instant start = properties.firstEventStartInstant()
                    .orElseThrow(() -> new ScheduleConfigurationException(
                            "База событий пуста: задайте app.game.first-event-start (ISO-8601 instant), "
                                    + "например 2026-12-10T18:00:00Z"));
            save(EventTimeline.startingAt(start), now);
            log.info("Создано первое событие со стартом {}", start);
        }

        GameEvent latest = events.findFirstByOrderByStartAtDesc()
                .orElseThrow(() -> new IllegalStateException("События отсутствуют сразу после создания"));

        int created = 0;
        while (!latest.getStartAt().isAfter(now)) {
            if (++created > MAX_EVENTS_PER_SYNC) {
                throw new ScheduleConfigurationException(
                        "Слишком большой разрыв в расписании: проверьте app.game.first-event-start");
            }
            latest = save(EventTimeline.startingAt(latest.getEndAt()), now);
            log.info("Создано следующее событие со стартом {}", latest.getStartAt());
        }

        syncStatuses(now);
    }

    private GameEvent save(EventTimeline timeline, Instant now) {
        EventStatus status = statusFor(timeline, now);
        GameEvent event = GameEvent.schedule(timeline, properties.zoneId().getId(), status, now);
        return events.save(event);
    }

    private EventStatus statusFor(EventTimeline timeline, Instant now) {
        if (!timeline.endAt().isAfter(now)) {
            return EventStatus.FINISHED;
        }
        if (!timeline.startAt().isAfter(now)) {
            return EventStatus.ACTIVE;
        }
        return EventStatus.SCHEDULED;
    }

    private void syncStatuses(Instant now) {
        for (GameEvent event : events.findByStatusIn(List.of(EventStatus.SCHEDULED, EventStatus.ACTIVE))) {
            EventStage stage = event.stageAt(now);
            if (stage == EventStage.FINISHED) {
                event.markFinished(now);
            } else if (stage != EventStage.REGISTRATION && event.getStatus() == EventStatus.SCHEDULED) {
                event.markActive(now);
            }
        }
    }
}
