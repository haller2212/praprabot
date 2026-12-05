package seraphim.dev.praprabot.common.exception;

public class ConfirmedPairImmutableException extends DomainException {

    public ConfirmedPairImmutableException() {
        super("Подтверждённую пару нельзя изменить до конца события");
    }
}
