package seraphim.dev.praprabot.event;

/**
 * Крупный статус события. Точный этап вычисляется из временных границ
 * ({@link seraphim.dev.praprabot.common.time.EventStage}).
 */
public enum EventStatus {
    SCHEDULED,
    ACTIVE,
    FINISHED,
    CANCELLED
}
