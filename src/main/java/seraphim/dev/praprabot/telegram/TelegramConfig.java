package seraphim.dev.praprabot.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import seraphim.dev.praprabot.common.config.TelegramProperties;

@Configuration
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
public class TelegramConfig {

    @Bean
    public HttpTelegramApi telegramApi(TelegramProperties properties, ObjectMapper objectMapper) {
        String token = properties.getBotToken();
        if (token == null || token.isBlank()) {
            throw new IllegalStateException(
                    "Telegram включён, но TELEGRAM_BOT_TOKEN не задан");
        }
        return new HttpTelegramApi(
                properties.getApiUrl(),
                token,
                objectMapper,
                properties.getPollTimeout().plusSeconds(15));
    }
}
