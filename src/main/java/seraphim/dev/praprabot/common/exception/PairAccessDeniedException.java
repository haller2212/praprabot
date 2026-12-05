package seraphim.dev.praprabot.common.exception;

public class PairAccessDeniedException extends DomainException {

    public PairAccessDeniedException() {
        super("Пара не относится к этому участнику");
    }
}
