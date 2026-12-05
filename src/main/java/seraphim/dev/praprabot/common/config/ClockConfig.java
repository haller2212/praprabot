package seraphim.dev.praprabot.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    @Bean
    public Clock clock(GameProperties properties) {
        return Clock.system(properties.zoneId());
    }
}
