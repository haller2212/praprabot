package seraphim.dev.praprabot.common.exception;

public class UserNotFoundException extends DomainException {

    public UserNotFoundException(long telegramId) {
        super("Пользователь не найден: telegramId=" + telegramId);
    }
}
