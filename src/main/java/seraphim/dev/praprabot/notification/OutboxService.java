package seraphim.dev.praprabot.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import seraphim.dev.praprabot.common.config.SchedulerProperties;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.telegram.TelegramSender;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Надёжная отправка уведомлений через outbox: сообщение сначала фиксируется в
 * БД, затем отправляется. Неудачи ретраятся с экспоненциальной задержкой,
 * исчерпав лимит — помечаются FAILED.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OutboxService {

    private static final Duration MAX_RETRY_DELAY = Duration.ofHours(1);

    private final OutboxRepository outbox;
    private final TelegramProperties telegramProperties;
    private final SchedulerProperties schedulerProperties;
    private final Clock clock;
    private final ObjectProvider<TelegramSender> senderProvider;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    /**
     * Добавляет сообщение в очередь. Повтор с тем же dedupKey игнорируется.
     */
    @Transactional
    public boolean enqueue(long chatId, String messageType, String text,
                           InlineKeyboardMarkup keyboard, String dedupKey) {
        if (dedupKey != null && outbox.existsByDedupKey(dedupKey)) {
            return false;
        }
        String payload;
        try {
            payload = objectMapper.writeValueAsString(new OutboxPayload(text, keyboard));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Не удалось сериализовать уведомление", e);
        }
        outbox.save(OutboxMessage.pending(chatId, messageType, payload, dedupKey, clock.instant()));
        return true;
    }

    public boolean enqueue(long chatId, String messageType, String text, String dedupKey) {
        return enqueue(chatId, messageType, text, null, dedupKey);
    }

    /**
     * Отправляет готовые сообщения. Внешний вызов Telegram выполняется вне
     * транзакции БД; результат каждой отправки фиксируется отдельно.
     */
    public OutboxDispatchResult dispatchDue() {
        if (!telegramProperties.isEnabled()) {
            return new OutboxDispatchResult(0, 0, 0);
        }
        TelegramSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            log.debug("Telegram включён, но отправитель ещё не сконфигурирован");
            return new OutboxDispatchResult(0, 0, 0);
        }

        Instant now = clock.instant();
        List<OutboxMessage> ready = outbox.findReady(
                OutboxStatus.PENDING, now, PageRequest.of(0, schedulerProperties.getOutboxBatchSize()));

        int sent = 0;
        int failed = 0;
        for (OutboxMessage message : ready) {
            OutboxPayload payload = parsePayload(message.getPayload());
            try {
                sender.sendMessage(message.getTelegramChatId(), payload.text(), payload.keyboard());
            } catch (RuntimeException e) {
                markFailed(message.getId(), message.getAttempts(), clock.instant(), e);
                failed++;
                continue;
            }

            // Ошибка фиксации SENT — это ошибка БД, а не ошибка Telegram.
            // Не следует записывать её как неудачную отправку: Telegram уже мог
            // принять сообщение, поэтому такой retry способен создать дубликат.
            markSent(message.getId());
            sent++;
        }
        return new OutboxDispatchResult(sent, failed, 0);
    }

    private OutboxPayload parsePayload(String raw) {
        try {
            OutboxPayload payload = objectMapper.readValue(raw, OutboxPayload.class);
            if (payload.text() == null) {
                return new OutboxPayload(raw, null);
            }
            return payload;
        } catch (JsonProcessingException e) {
            return new OutboxPayload(raw, null);
        }
    }

    private void markSent(long messageId) {
        transactionTemplate.executeWithoutResult(status ->
                outbox.findById(messageId).ifPresent(message -> message.markSent(clock.instant())));
    }

    private void markFailed(long messageId, int attempts, Instant now, RuntimeException error) {
        Instant nextAttemptAt = nextAttemptAt(now, attempts);
        transactionTemplate.executeWithoutResult(status ->
                outbox.findById(messageId).ifPresent(message -> message.markAttemptFailed(
                        error.getMessage(), nextAttemptAt, schedulerProperties.getOutboxMaxAttempts())));
        log.warn("Отправка outbox id={} не удалась (попытка {}): {}",
                messageId, attempts + 1, error.getMessage());
    }

    private Instant nextAttemptAt(Instant now, int attempts) {
        long multiplier = 1L << Math.min(attempts, 10);
        Duration delay = schedulerProperties.getOutboxRetryDelay().multipliedBy(multiplier);
        if (delay.compareTo(MAX_RETRY_DELAY) > 0) {
            delay = MAX_RETRY_DELAY;
        }
        return now.plus(delay);
    }
}
