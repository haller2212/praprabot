package seraphim.dev.praprabot.pair;

public enum DissolutionReason {
    /** Один из участников отказался. */
    DECLINED,
    /** Пара не подтверждена обоими к дедлайну. */
    TIMEOUT,
    /** Участник отказался от участия в условии. */
    WITHDRAWN,
    /** Участник удалил свои данные. */
    DELETED,
    /** Пара отменена администратором вручную. */
    ADMIN_CANCELLED,
    /** Событие отменено администратором. */
    EVENT_CANCELLED
}
