package seraphim.dev.praprabot.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.config.SchedulerProperties;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.telegram.TelegramSender;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class OutboxService {

    private static final Duration MAX_RETRY_DELAY = Duration.ofHours(1);
    private static final Duration CLAIM_LEASE = Duration.ofMinutes(2);

    private final OutboxRepository outbox;
    private final TelegramProperties telegramProperties;
    private final SchedulerProperties schedulerProperties;
    private final Clock clock;
    private final ObjectProvider<TelegramSender> senderProvider;
    private final ObjectMapper objectMapper;

    /**
     * FAILED можно повторно поставить тем же dedupKey. Активные и уже отправленные
     * записи остаются дедуплицированными.
     */
    @Transactional
    public boolean enqueue(long chatId, String messageType, String text,
                           InlineKeyboardMarkup keyboard, String dedupKey) {
        String payload = serializePayload(text, keyboard);
        Instant now = clock.instant();

        if (dedupKey != null) {
            var existing = outbox.findByDedupKeyForUpdate(dedupKey);
            if (existing.isPresent()) {
                OutboxMessage message = existing.get();
                if (message.getStatus() != OutboxStatus.FAILED) return false;
                message.requeue(chatId, messageType, payload, now);
                return true;
            }
        }

        outbox.save(OutboxMessage.pending(chatId, messageType, payload, dedupKey, now));
        return true;
    }

    @Transactional
    public boolean enqueue(long chatId, String messageType, String text, String dedupKey) {
        return enqueue(chatId, messageType, text, null, dedupKey);
    }

    public OutboxDispatchResult dispatchDue() {
        if (!telegramProperties.isEnabled()) return new OutboxDispatchResult(0, 0, 0);
        TelegramSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            log.debug("Telegram включён, но отправитель ещё не сконфигурирован");
            return new OutboxDispatchResult(0, 0, 0);
        }

        Instant now = clock.instant();
        String claimToken = UUID.randomUUID().toString();
        outbox.claimDue(now, now.plus(CLAIM_LEASE), claimToken,
                schedulerProperties.getOutboxBatchSize());
        List<OutboxMessage> claimed = outbox.findAllByClaimTokenOrderById(claimToken);

        int sent = 0;
        int failed = 0;
        for (OutboxMessage message : claimed) {
            OutboxPayload payload = parsePayload(message.getPayload());
            try {
                sender.sendMessage(message.getTelegramChatId(), payload.text(), payload.keyboard());
            } catch (RuntimeException e) {
                String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                int updated = outbox.markFailedIfClaimed(message.getId(), claimToken, truncate(error, 2000),
                        nextAttemptAt(clock.instant(), message.getAttempts()),
                        schedulerProperties.getOutboxMaxAttempts());
                if (updated == 1) failed++;
                log.warn("Отправка outbox id={} не удалась (попытка {}): {}",
                        message.getId(), message.getAttempts() + 1, error);
                continue;
            }

            // Сбой БД не трактуем как ошибку Telegram: запрос уже мог быть принят API.
            if (outbox.markSentIfClaimed(message.getId(), claimToken, clock.instant()) == 1) sent++;
        }
        return new OutboxDispatchResult(sent, failed, 0);
    }

    private String serializePayload(String text, InlineKeyboardMarkup keyboard) {
        try {
            return objectMapper.writeValueAsString(new OutboxPayload(text, keyboard));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Не удалось сериализовать уведомление", e);
        }
    }

    private OutboxPayload parsePayload(String raw) {
        try {
            OutboxPayload payload = objectMapper.readValue(raw, OutboxPayload.class);
            return payload.text() == null ? new OutboxPayload(raw, null) : payload;
        } catch (JsonProcessingException e) {
            return new OutboxPayload(raw, null);
        }
    }

    private Instant nextAttemptAt(Instant now, int attempts) {
        long multiplier = 1L << Math.min(attempts, 10);
        Duration delay = schedulerProperties.getOutboxRetryDelay().multipliedBy(multiplier);
        if (delay.compareTo(MAX_RETRY_DELAY) > 0) delay = MAX_RETRY_DELAY;
        return now.plus(delay);
    }

    private String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
