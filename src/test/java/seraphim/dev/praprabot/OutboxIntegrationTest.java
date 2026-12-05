package seraphim.dev.praprabot;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import seraphim.dev.praprabot.notification.OutboxDispatchResult;
import seraphim.dev.praprabot.notification.OutboxMessage;
import seraphim.dev.praprabot.notification.OutboxRepository;
import seraphim.dev.praprabot.notification.OutboxService;
import seraphim.dev.praprabot.notification.OutboxStatus;
import seraphim.dev.praprabot.telegram.TelegramSender;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Outbox на реальной БД: дедупликация, успешная отправка и ретраи с переходом
 * в FAILED после исчерпания попыток.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
@Import(OutboxIntegrationTest.FakeSenderConfig.class)
@TestPropertySource(properties = {
        "app.game.first-event-start=2030-01-01T00:00:00Z",
        "app.game.timezone=UTC",
        "app.telegram.enabled=true",
        "app.telegram.bot-token=test-token",
        "app.telegram.polling-enabled=false",
        "app.scheduler.enabled=false",
        "app.scheduler.outbox-max-attempts=2",
        "app.scheduler.outbox-retry-delay=1s"
})
class OutboxIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private FakeSender sender;

    @BeforeEach
    void resetSender() {
        sender.reset();
    }

    @Test
    void ignoresDuplicateDedupKey() {
        assertThat(outboxService.enqueue(1L, "TEST", "hello", "dedup-1")).isTrue();
        assertThat(outboxService.enqueue(1L, "TEST", "hello", "dedup-1")).isFalse();

        assertThat(outboxRepository.count()).isEqualTo(1);
    }

    @Test
    void sendsMessageAndMarksItSent() {
        outboxService.enqueue(100L, "TEST", "hello", "dedup-2");

        OutboxDispatchResult result = outboxService.dispatchDue();

        assertThat(result.sent()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        assertThat(sender.sentCount()).isEqualTo(1);

        OutboxMessage message = outboxRepository.findAll().getFirst();
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(message.getSentAt()).isNotNull();
    }

    @Test
    void retriesFailureAndMarksMessageFailedAfterMaxAttempts() {
        outboxService.enqueue(101L, "TEST", "boom", "dedup-3");
        sender.failNext();

        OutboxDispatchResult first = outboxService.dispatchDue();

        assertThat(first.failed()).isEqualTo(1);
        OutboxMessage message = outboxRepository.findAll().getFirst();
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(message.getAttempts()).isEqualTo(1);
        assertThat(message.getNextAttemptAt()).isAfter(Instant.now());

        message.setNextAttemptAt(Instant.now().minusSeconds(1));
        outboxRepository.saveAndFlush(message);
        sender.failNext();

        OutboxDispatchResult second = outboxService.dispatchDue();

        assertThat(second.failed()).isEqualTo(1);
        OutboxMessage failed = outboxRepository.findById(message.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(failed.getAttempts()).isEqualTo(2);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeSenderConfig {

        @Bean
        @Primary
        FakeSender fakeSender() {
            return new FakeSender();
        }
    }

    static class FakeSender implements TelegramSender {

        private final AtomicInteger sent = new AtomicInteger();
        private volatile boolean failNext;

        @Override
        public void sendMessage(long chatId, String text,
                                seraphim.dev.praprabot.telegram.InlineKeyboardMarkup keyboard) {
            if (failNext) {
                failNext = false;
                throw new IllegalStateException("Telegram недоступен");
            }
            sent.incrementAndGet();
        }

        void failNext() {
            failNext = true;
        }

        int sentCount() {
            return sent.get();
        }

        void reset() {
            sent.set(0);
            failNext = false;
        }
    }
}
