package seraphim.dev.praprabot.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import seraphim.dev.praprabot.participant.DeletionService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Обходит актуальные события и запускает обработку их временных этапов.
 * Ошибка в одном событии не останавливает обработку остальных.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventLifecycleService {

    static final Duration RELEVANCE_WINDOW = Duration.ofDays(7);

    private final EventRepository events;
    private final EventLifecycleProcessor processor;
    private final DeletionService deletionService;
    private final Clock clock;

    public void processDueEvents() {
        Instant now = clock.instant();
        List<GameEvent> relevant = events.findRelevant(now.minus(RELEVANCE_WINDOW), EventStatus.CANCELLED);
        for (GameEvent event : relevant) {
            try {
                processor.processEvent(event.getId());
            } catch (RuntimeException e) {
                log.error("Ошибка обработки события eventId={}", event.getId(), e);
            }
        }
        deletionService.processDueDeletions(now);
    }
}
