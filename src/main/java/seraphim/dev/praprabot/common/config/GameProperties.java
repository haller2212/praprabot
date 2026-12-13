package seraphim.dev.praprabot.common.config;

import jakarta.annotation.PostConstruct;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Настройки игры: часовой пояс, старт первого события и лимиты предпочтений.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.game")
public class GameProperties {

    /**
     * Часовой пояс отображения дат. Все расчёты и хранение — в UTC.
     */
    @NotBlank
    private String timezone = "Europe/Moscow";

    /**
     * ISO-8601 момент старта первого события. Обязателен, если в БД ещё нет событий.
     */
    private String firstEventStart;

    @Min(0)
    private int maxPositivePreferences = 3;

    @Min(0)
    private int maxNegativePreferences = 3;

    /**
     * Разрешать первичный подбор сразу после получения предпочтений от всех участников,
     * не дожидаясь конца первых 24 часов.
     */
    private boolean earlyMatchingEnabled = false;

    @PostConstruct
    void validate() {
        zoneId();
        firstEventStartInstant();
    }

    public ZoneId zoneId() {
        try {
            return ZoneId.of(timezone);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Некорректный app.game.timezone: " + timezone, e);
        }
    }

    public Optional<Instant> firstEventStartInstant() {
        if (firstEventStart == null || firstEventStart.isBlank()) {
            return Optional.empty();
        }
        String value = firstEventStart.trim();
        try {
            return Optional.of(Instant.parse(value));
        } catch (DateTimeParseException instantError) {
            try {
                return Optional.of(OffsetDateTime.parse(value).toInstant());
            } catch (DateTimeParseException offsetError) {
                throw new IllegalStateException(
                        "app.game.first-event-start должен быть ISO-8601 временем, например "
                                + "2026-12-10T18:00:00Z или 2026-12-10T22:00:00+04:00; получено: " + firstEventStart,
                        offsetError);
            }
        }
    }
}
