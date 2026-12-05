package seraphim.dev.praprabot.common.exception;

public class EventNotFoundException extends DomainException {

    public EventNotFoundException(long eventId) {
        super("Событие не найдено: " + eventId);
    }
}
