package seraphim.dev.praprabot.common.config;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GamePropertiesTest {

    @Test
    void parsesUtcInstant() {
        GameProperties properties = new GameProperties();
        properties.setFirstEventStart("2026-12-10T18:00:00Z");

        assertThat(properties.firstEventStartInstant())
                .contains(Instant.parse("2026-12-10T18:00:00Z"));
    }

    @Test
    void parsesOffsetDateTime() {
        GameProperties properties = new GameProperties();
        properties.setFirstEventStart("2026-12-06T19:00:00+04:00");

        assertThat(properties.firstEventStartInstant())
                .contains(Instant.parse("2026-12-06T15:00:00Z"));
    }

    @Test
    void rejectsTruncatedValueWithClearError() {
        GameProperties properties = new GameProperties();
        properties.setFirstEventStart("2026-12-05T18:30:00+04:");

        assertThatThrownBy(properties::firstEventStartInstant)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("first-event-start");
    }
}
