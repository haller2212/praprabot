package seraphim.dev.praprabot.common.exception;

public class NotRegisteredException extends DomainException {

    public NotRegisteredException() {
        super("Пользователь не зарегистрирован на событие");
    }
}
