package seraphim.dev.praprabot.common.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.telegram")
public class TelegramProperties {

    private boolean enabled = false;

    private String botToken;

    private String username;

    private List<Long> adminIds = new ArrayList<>();

    /**
     * Таймаут long polling getUpdates.
     */
    private Duration pollTimeout = Duration.ofSeconds(25);

    /**
     * Пауза между запросами getUpdates при пустом ответе.
     */
    private Duration pollInterval = Duration.ofSeconds(1);

    public boolean isAdmin(long telegramId) {
        return adminIds != null && adminIds.contains(telegramId);
    }
}
