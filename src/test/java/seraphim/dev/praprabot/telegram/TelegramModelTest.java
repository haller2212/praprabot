package seraphim.dev.praprabot.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TelegramModelTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void readsMessageUpdate() throws Exception {
        String json = """
                {
                  "update_id": 42,
                  "message": {
                    "message_id": 7,
                    "chat": {"id": 500, "type": "private"},
                    "from": {"id": 100, "username": "alice", "first_name": "Alice", "is_bot": false},
                    "text": "/start"
                  }
                }
                """;

        TelegramUpdate update = objectMapper.readValue(json, TelegramUpdate.class);

        assertThat(update.updateId()).isEqualTo(42);
        assertThat(update.message().messageId()).isEqualTo(7);
        assertThat(update.message().chat().id()).isEqualTo(500);
        assertThat(update.message().from().id()).isEqualTo(100);
        assertThat(update.message().from().username()).isEqualTo("alice");
        assertThat(update.message().from().firstName()).isEqualTo("Alice");
        assertThat(update.message().from().isBot()).isFalse();
        assertThat(update.message().text()).isEqualTo("/start");
        assertThat(update.callbackQuery()).isNull();
    }

    @Test
    void readsCallbackQueryUpdate() throws Exception {
        String json = """
                {
                  "update_id": 43,
                  "callback_query": {
                    "id": "cb-1",
                    "from": {"id": 100, "first_name": "Alice", "is_bot": false},
                    "message": {
                      "message_id": 8,
                      "chat": {"id": 500, "type": "private"}
                    },
                    "data": "confirm:12"
                  }
                }
                """;

        TelegramUpdate update = objectMapper.readValue(json, TelegramUpdate.class);

        assertThat(update.callbackQuery().id()).isEqualTo("cb-1");
        assertThat(update.callbackQuery().data()).isEqualTo("confirm:12");
        assertThat(update.callbackQuery().message().chat().id()).isEqualTo(500);
        assertThat(update.message()).isNull();
    }
}
