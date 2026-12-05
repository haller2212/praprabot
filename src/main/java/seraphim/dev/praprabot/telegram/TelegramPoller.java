package seraphim.dev.praprabot.telegram;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.notification.OutboxService;

import java.util.List;

/**
 * Long polling getUpdates. Смещение хранится в памяти, а после рестарта
 * восстанавливается по максимальному update_id из processed_updates.
 */
@Component
@ConditionalOnProperty(name = {"app.telegram.enabled", "app.telegram.polling-enabled"},
        havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class TelegramPoller {

    private final TelegramApi api;
    private final TelegramUpdateHandler handler;
    private final ProcessedUpdateRepository processedUpdates;
    private final TelegramProperties properties;
    private final OutboxService outboxService;

    private long offset = -1;

    @Scheduled(fixedDelayString = "${app.telegram.poll-interval-ms:1000}")
    public void poll() {
        if (offset < 0) {
            offset = processedUpdates.findMaxUpdateId().map(id -> id + 1).orElse(0L);
        }

        List<TelegramUpdate> updates;
        try {
            updates = api.getUpdates(offset, properties.getPollTimeout());
        } catch (RuntimeException e) {
            log.warn("Не удалось получить updates: {}", e.getMessage());
            return;
        }
        if (updates.isEmpty()) {
            return;
        }

        for (TelegramUpdate update : updates) {
            handler.handle(update);
            offset = Math.max(offset, update.updateId() + 1);
        }
        outboxService.dispatchDue();
    }
}
