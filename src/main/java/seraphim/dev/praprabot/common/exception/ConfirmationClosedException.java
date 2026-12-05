package seraphim.dev.praprabot.common.exception;

public class ConfirmationClosedException extends DomainException {

    public ConfirmationClosedException(String message) {
        super(message);
    }

    public ConfirmationClosedException() {
        super("Окно подтверждения пар закрыто");
    }
}
