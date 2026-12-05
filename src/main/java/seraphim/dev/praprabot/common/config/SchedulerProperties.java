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
     * Периодичность проверки временных этапов событий.
     */
    private Duration tickInterval = Duration.ofSeconds(20);

    private int outboxBatchSize = 50;

    private int outboxMaxAttempts = 5;

    private Duration outboxRetryDelay = Duration.ofSeconds(30);
}
