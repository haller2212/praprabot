package seraphim.dev.praprabot.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import seraphim.dev.praprabot.common.config.SchedulerProperties;
import seraphim.dev.praprabot.common.config.TelegramProperties;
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

    /**
     * Добавляет сообщение в очередь. Повтор с тем же dedupKey игнорируется.
     */
    @Transactional
    public boolean enqueue(long chatId, String messageType, String payload, String dedupKey) {
        if (dedupKey != null && outbox.existsByDedupKey(dedupKey)) {
            return false;
        }
        outbox.save(OutboxMessage.pending(chatId, messageType, payload, dedupKey, clock.instant()));
        return true;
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
            try {
                sender.sendMessage(message.getTelegramChatId(), message.getPayload());
                markSent(message.getId());
                sent++;
            } catch (RuntimeException e) {
                markFailed(message.getId(), message.getAttempts(), now, e);
                failed++;
            }
        }
        return new OutboxDispatchResult(sent, failed, 0);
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
