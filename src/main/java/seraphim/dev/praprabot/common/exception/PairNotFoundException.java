package seraphim.dev.praprabot.common.exception;

public class PairNotFoundException extends DomainException {

    public PairNotFoundException(long pairId) {
        super("Пара не найдена: " + pairId);
    }
}
