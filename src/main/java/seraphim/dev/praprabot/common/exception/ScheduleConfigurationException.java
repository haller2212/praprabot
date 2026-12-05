package seraphim.dev.praprabot.common.exception;

/**
 * Некорректная конфигурация расписания (например, не задан старт первого события).
 */
public class ScheduleConfigurationException extends DomainException {

    public ScheduleConfigurationException(String message) {
        super(message);
    }
}
