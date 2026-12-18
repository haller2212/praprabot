package seraphim.dev.praprabot.common.time;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Календарь молитвенного условия (ТЗ v2.0, время Московское).
 *
 * <p>Условие длится 14 суток с субботы по пятницу второй недели. Регистрация
 * открывается в пятницу за неделю до старта в 20:00 и закрывается в пятницу
 * перед стартом в 20:00. Предпочтения — до субботы 15:00; подбор идёт
 * раундами в субботу 15:00/20:00 и воскресенье 11:00; финальный дедлайн
 * подтверждения — воскресенье 15:00.
 */
public record EventTimeline(Instant startAt, Instant endAt, Instant registrationOpenAt) {

    public static final Duration EVENT_DURATION = Duration.ofDays(14);
    public static final Duration REGISTRATION_LEAD = Duration.ofDays(7).plusHours(4);
    public static final Duration PREPARATION_LEAD = Duration.ofHours(4);
    public static final Duration PREFERENCES_WINDOW = Duration.ofHours(15);
    public static final Duration MATCHING_WINDOW = Duration.ofHours(39);
    public static final Duration SECOND_MATCHING_DELAY = Duration.ofHours(20);
    public static final Duration REMINDER_DELAY = Duration.ofHours(33);
    public static final Duration LAST_MATCHING_DELAY = Duration.ofHours(35);
    public static final Duration WEEK_REMINDER_DELAY = Duration.ofDays(7).plusHours(12);
    public static final Duration FEEDBACK_DELAY = Duration.ofDays(13).plusHours(20);

    public EventTimeline {
        Objects.requireNonNull(startAt, "startAt");
        Objects.requireNonNull(endAt, "endAt");
        Objects.requireNonNull(registrationOpenAt, "registrationOpenAt");
    }

    public static EventTimeline startingAt(Instant startAt) {
        Objects.requireNonNull(startAt, "startAt");
        return new EventTimeline(startAt, startAt.plus(EVENT_DURATION), startAt.minus(REGISTRATION_LEAD));
    }

    public EventStage stageAt(Instant now) {
        Objects.requireNonNull(now, "now");
        if (now.isBefore(registrationCloseAt())) {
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
        return !now.isBefore(registrationOpenAt) && now.isBefore(registrationCloseAt());
    }

    public boolean isPreferencesOpenAt(Instant now) {
        Objects.requireNonNull(now, "now");
        return !now.isBefore(registrationCloseAt()) && now.isBefore(preferencesDeadline());
    }

    /**
     * Активное условие: с субботы 00:00 по пятницу включительно.
     */
    public boolean contains(Instant now) {
        Objects.requireNonNull(now, "now");
        return !now.isBefore(startAt) && now.isBefore(endAt);
    }

    public Instant registrationCloseAt() {
        return startAt.minus(PREPARATION_LEAD);
    }

    public Instant preferencesOpenAt() {
        return registrationCloseAt();
    }

    public Instant preferencesDeadline() {
        return startAt.plus(PREFERENCES_WINDOW);
    }

    public Instant firstMatchingAt() {
        return preferencesDeadline();
    }

    public Instant secondMatchingAt() {
        return startAt.plus(SECOND_MATCHING_DELAY);
    }

    public Instant reminderAt() {
        return startAt.plus(REMINDER_DELAY);
    }

    public Instant lastMatchingAt() {
        return startAt.plus(LAST_MATCHING_DELAY);
    }

    public Instant matchingDeadline() {
        return startAt.plus(MATCHING_WINDOW);
    }

    public Instant weekReminderAt() {
        return startAt.plus(WEEK_REMINDER_DELAY);
    }

    public Instant feedbackAt() {
        return startAt.plus(FEEDBACK_DELAY);
    }
}
