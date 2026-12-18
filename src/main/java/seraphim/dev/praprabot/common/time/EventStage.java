package seraphim.dev.praprabot.common.time;

/**
 * Этап события, вычисляемый из сохранённых временных границ (ТЗ v2.0).
 */
public enum EventStage {

    /** Регистрация открыта: с пятницы 20:00 за неделю до старта до пятницы 20:00 перед стартом. */
    REGISTRATION,

    /** Пятница 20:00 — суббота 15:00: персональные списки и выбор предпочтений. */
    PREFERENCES,

    /** Суббота 15:00 — воскресенье 15:00: предложения, подтверждения, раунды подбора. */
    CONFIRMATION,

    /** После воскресенья 15:00: пары сформированы до конца условия. */
    LOCKED,

    /** Условие завершено. */
    FINISHED;

    public boolean allowsRegistration() {
        return this == REGISTRATION;
    }

    public boolean allowsPreferences() {
        return this == PREFERENCES;
    }

    public boolean allowsConfirmations() {
        return this == CONFIRMATION;
    }

    public boolean isFinished() {
        return this == FINISHED;
    }
}
