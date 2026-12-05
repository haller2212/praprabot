package seraphim.dev.praprabot.common.exception;

public class RegistrationClosedException extends DomainException {

    public RegistrationClosedException() {
        super("Регистрация на событие закрыта");
    }
}
