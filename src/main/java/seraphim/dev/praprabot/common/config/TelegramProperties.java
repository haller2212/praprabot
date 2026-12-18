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

    private String apiUrl = "https://api.telegram.org";

    /**
     * Включает long polling. Отключается в тестах, чтобы не ходить в сеть.
     */
    private boolean pollingEnabled = true;

    private List<Long> adminIds = new ArrayList<>();

    /**
     * Telegram ID владельца проекта (единственный владелец).
     */
    private Long ownerId;

    /**
     * Таймаут long polling getUpdates.
     */
    private Duration pollTimeout = Duration.ofSeconds(25);

    /**
     * Пауза между запросами getUpdates при пустом ответе, мс.
     */
    private long pollIntervalMs = 1000;

    public boolean isAdmin(long telegramId) {
        return adminIds != null && adminIds.contains(telegramId);
    }
}
