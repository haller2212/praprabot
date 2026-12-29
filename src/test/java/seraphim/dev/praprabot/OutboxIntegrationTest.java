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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Outbox на реальной БД: дедупликация, успешная отправка и ретраи с переходом
 * в FAILED после исчерпания попыток.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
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
        outboxRepository.deleteAll();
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

    @Test
    void requeuesFailedMessageWithSameDedupKeyAndResetsAttempts() {
        outboxService.enqueue(102L, "TEST", "boom", "dedup-retry");
        sender.failNext();
        outboxService.dispatchDue();
        OutboxMessage message = outboxRepository.findAll().getFirst();
        message.setNextAttemptAt(Instant.now().minusSeconds(1));
        outboxRepository.saveAndFlush(message);
        sender.failNext();
        outboxService.dispatchDue();

        assertThat(outboxRepository.findById(message.getId()).orElseThrow().getStatus())
                .isEqualTo(OutboxStatus.FAILED);
        assertThat(outboxService.enqueue(102L, "TEST", "recovered", "dedup-retry")).isTrue();
        OutboxMessage requeued = outboxRepository.findById(message.getId()).orElseThrow();
        assertThat(requeued.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(requeued.getAttempts()).isZero();
        assertThat(requeued.getLastError()).isNull();
        assertThat(requeued.getPayload()).contains("recovered");
        assertThat(outboxService.enqueue(102L, "TEST", "duplicate", "dedup-retry")).isFalse();
    }

    @Test
    void expiredProcessingLeaseCanBeClaimedAgain() {
        outboxService.enqueue(103L, "TEST", "lease", "dedup-lease");
        Instant now = Instant.now();
        List<Long> first = outboxRepository.claimDue(now, now.plusSeconds(60), "first-claim", 10);
        assertThat(first).hasSize(1);
        OutboxMessage processing = outboxRepository.findById(first.getFirst()).orElseThrow();
        assertThat(processing.getStatus()).isEqualTo(OutboxStatus.PROCESSING);

        List<Long> recovered = outboxRepository.claimDue(now.plusSeconds(61), now.plusSeconds(121),
                "second-claim", 10);
        assertThat(recovered).containsExactly(processing.getId());
        assertThat(outboxRepository.findById(processing.getId()).orElseThrow().getClaimToken())
                .isEqualTo("second-claim");
    }

    @Test
    void concurrentClaimsNeverReturnTheSameMessage() throws Exception {
        outboxService.enqueue(104L, "TEST", "one", "dedup-concurrent-1");
        outboxService.enqueue(105L, "TEST", "two", "dedup-concurrent-2");
        Instant now = Instant.now();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<List<Long>> first = executor.submit(() -> {
                start.await();
                return outboxRepository.claimDue(now, now.plusSeconds(60), "claim-a", 1);
            });
            Future<List<Long>> second = executor.submit(() -> {
                start.await();
                return outboxRepository.claimDue(now, now.plusSeconds(60), "claim-b", 1);
            });
            start.countDown();
            List<Long> firstIds = first.get();
            List<Long> secondIds = second.get();
            assertThat(firstIds).hasSize(1);
            assertThat(secondIds).hasSize(1);
            assertThat(secondIds.getFirst()).isNotEqualTo(firstIds.getFirst());
        }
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
