package seraphim.dev.praprabot.matching;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MatchingConfig {

    @Bean
    public MatchingSolver matchingSolver() {
        return new MatchingSolver();
    }
}
