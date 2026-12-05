package seraphim.dev.praprabot.common.time;

/**
 * Этап события, вычисляемый из сохранённых временных границ.
 */
public enum EventStage {

    /** Регистрация открыта, событие ещё не началось. */
    REGISTRATION,

    /** Первые 24 часа: список участников, сбор и изменение предпочтений. */
    PREFERENCES,

    /** 24–48 часов: подтверждение пар и повторный подбор. */
    CONFIRMATION,

    /** После 48 часов: подбор закрыт до конца события. */
    LOCKED,

    /** Событие завершено. */
    FINISHED;

    public boolean allowsRegistration() {
        return this == REGISTRATION;
    }

    public boolean allowsPreferences() {
        return this == PREFERENCES;
    }

    public boolean allowsPairSelection() {
        return this == PREFERENCES || this == CONFIRMATION;
    }

    public boolean allowsConfirmations() {
        return this == CONFIRMATION;
    }

    public boolean isFinished() {
        return this == FINISHED;
    }
}
