package seraphim.dev.praprabot.common.time;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Временные границы одного события. Единственный источник истины для всех
 * расчётов этапов: в БД хранятся те же три момента, поэтому после перезапуска
 * поведение не меняется.
 */
public record EventTimeline(Instant startAt, Instant endAt, Instant registrationOpenAt) {

    public static final Duration EVENT_DURATION = Duration.ofDays(14);
    public static final Duration REGISTRATION_LEAD = Duration.ofHours(72);
    public static final Duration PREFERENCES_WINDOW = Duration.ofHours(24);
    public static final Duration MATCHING_WINDOW = Duration.ofHours(48);

    public EventTimeline {
        Objects.requireNonNull(startAt, "startAt");
        Objects.requireNonNull(endAt, "endAt");
        Objects.requireNonNull(registrationOpenAt, "registrationOpenAt");
    }

    public static EventTimeline startingAt(Instant startAt) {
        Objects.requireNonNull(startAt, "startAt");
        return new EventTimeline(startAt, startAt.plus(EVENT_DURATION), startAt.minus(REGISTRATION_LEAD));
    }

    /**
     * Этап в момент {@code now}; ровно в граничный момент действует следующее состояние.
     */
    public EventStage stageAt(Instant now) {
        Objects.requireNonNull(now, "now");
        if (now.isBefore(startAt)) {
            return EventStage.REGISTRATION;
        }
        if (now.isBefore(preferencesDeadline())) {
            return EventStage.PREFERENCES;
        }
        if (now.isBefore(matchingDeadline())) {
            return EventStage.CONFIRMATION;
        }
        if (now.isBefore(endAt)) {
            return EventStage.LOCKED;
        }
        return EventStage.FINISHED;
    }

    public boolean isRegistrationOpenAt(Instant now) {
        Objects.requireNonNull(now, "now");
        return !now.isBefore(registrationOpenAt) && now.isBefore(startAt);
    }

    public boolean contains(Instant now) {
        Objects.requireNonNull(now, "now");
        return !now.isBefore(startAt) && now.isBefore(endAt);
    }

    public Instant preferencesDeadline() {
        return startAt.plus(PREFERENCES_WINDOW);
    }

    public Instant matchingDeadline() {
        return startAt.plus(MATCHING_WINDOW);
    }
}
