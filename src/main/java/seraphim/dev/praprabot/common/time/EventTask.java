package seraphim.dev.praprabot.common.time;

import java.time.Instant;

/**
 * Задачи планировщика, которые выполняются один раз на событие. Значение
 * сохраняется в event_stage_executions и обеспечивает идемпотентность.
 */
public enum EventTask {

    /** Регистрация на событие открылась (за 72 часа). */
    REGISTRATION_OPENED,

    /** Событие началось: рассылка списка участников, открытие предпочтений. */
    EVENT_STARTED,

    /** Окно предпочтений закрыто: первичный подбор. */
    PREFERENCES_CLOSED,

    /** Дедлайн подтверждений: роспуск неподтверждённых пар и приоритеты. */
    CONFIRMATION_CLOSED,

    /** Событие завершено. */
    EVENT_FINISHED;

    public static EventTask forStageStart(EventStage stage) {
        return switch (stage) {
            case REGISTRATION -> REGISTRATION_OPENED;
            case PREFERENCES -> EVENT_STARTED;
            case CONFIRMATION -> PREFERENCES_CLOSED;
            case LOCKED -> CONFIRMATION_CLOSED;
            case FINISHED -> EVENT_FINISHED;
        };
    }

    public boolean isDue(EventTimeline timeline, Instant now) {
        return switch (this) {
            case REGISTRATION_OPENED -> !now.isBefore(timeline.registrationOpenAt());
            case EVENT_STARTED -> !now.isBefore(timeline.startAt());
            case PREFERENCES_CLOSED -> !now.isBefore(timeline.preferencesDeadline());
            case CONFIRMATION_CLOSED -> !now.isBefore(timeline.matchingDeadline());
            case EVENT_FINISHED -> !now.isBefore(timeline.endAt());
        };
    }
}
