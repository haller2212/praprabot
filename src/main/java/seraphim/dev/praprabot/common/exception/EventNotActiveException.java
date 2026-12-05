package seraphim.dev.praprabot.common.exception;

public class EventNotActiveException extends DomainException {

    public EventNotActiveException() {
        super("Сейчас нет активного события");
    }
}
