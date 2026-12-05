package seraphim.dev.praprabot.registration;

/**
 * Статус участия пользователя в конкретном событии.
 */
public enum ParticipantStatus {
    REGISTERED,
    CANCELLED,
    /** Участнику назначена пара, ожидается подтверждение. */
    MATCHED,
    /** Пара подтверждена обоими участниками. */
    CONFIRMED,
    /** Участник остался без пары к дедлайну и получил приоритет на следующее событие. */
    WITHOUT_PAIR
}
