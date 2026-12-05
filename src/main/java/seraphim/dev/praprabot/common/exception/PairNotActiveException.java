package seraphim.dev.praprabot.common.exception;

public class PairNotActiveException extends DomainException {

    public PairNotActiveException() {
        super("Пара уже распущена");
    }
}
