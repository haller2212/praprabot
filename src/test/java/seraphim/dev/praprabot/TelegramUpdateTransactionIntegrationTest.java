package seraphim.dev.praprabot;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import seraphim.dev.praprabot.telegram.ProcessedUpdateRepository;
import seraphim.dev.praprabot.telegram.TelegramApi;
import seraphim.dev.praprabot.telegram.TelegramCallbackQuery;
import seraphim.dev.praprabot.telegram.TelegramChat;
import seraphim.dev.praprabot.telegram.TelegramMessage;
import seraphim.dev.praprabot.telegram.TelegramUpdate;
import seraphim.dev.praprabot.telegram.TelegramUpdateHandler;
import seraphim.dev.praprabot.telegram.TelegramUser;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "app.game.first-event-start=2030-01-01T00:00:00Z",
        "app.game.timezone=UTC",
        "app.telegram.enabled=true",
        "app.telegram.bot-token=test-token",
        "app.telegram.polling-enabled=false",
        "app.scheduler.enabled=false"
})
class TelegramUpdateTransactionIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TelegramUpdateHandler handler;

    @Autowired
    private UserRepository users;

    @Autowired
    private ProcessedUpdateRepository processedUpdates;

    @MockBean
    private TelegramApi api;

    @Test
    void savesProcessedMarkerAfterTransactionalBusinessException() {
        long telegramId = 987654321L;
        long updateId = 987654321L;
        users.saveAndFlush(new User(telegramId, "integration-user", "Test", "User", Instant.now()));

        TelegramUser from = new TelegramUser(telegramId, "integration-user", "Test", "User", false);
        TelegramMessage message = new TelegramMessage(
                1L, new TelegramChat(telegramId, "private"), from, "callback");
        TelegramCallbackQuery callback = new TelegramCallbackQuery(
                "callback-" + updateId, from, message, "register_confirm");

        handler.handle(new TelegramUpdate(updateId, null, callback));

        assertThat(processedUpdates.existsByUpdateId(updateId)).isTrue();
        verify(api).answerCallbackQuery("callback-" + updateId,
                "Регистрация на событие закрыта.");
    }
}
