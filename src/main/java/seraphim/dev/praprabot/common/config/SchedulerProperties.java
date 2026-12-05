package seraphim.dev.praprabot.common.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.scheduler")
public class SchedulerProperties {

    /**
     * Включает фоновый планировщик. В тестах отключается, чтобы не влиять на сценарии.
     */
    private boolean enabled = true;

    /**
     * Периодичность проверки временных этапов событий, мс.
     */
    private long tickIntervalMs = 20_000;

    private int outboxBatchSize = 50;

    private int outboxMaxAttempts = 5;

    private Duration outboxRetryDelay = Duration.ofSeconds(30);
}
