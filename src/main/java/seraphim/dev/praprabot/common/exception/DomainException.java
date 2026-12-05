package seraphim.dev.praprabot.common.exception;

/**
 * Нарушение бизнес-правила игры. Сообщение предназначено для логов и,
 * при необходимости, для пользователя (тексты бота живут отдельно).
 */
public class DomainException extends RuntimeException {

    public DomainException(String message) {
        super(message);
    }

    public DomainException(String message, Throwable cause) {
        super(message, cause);
    }
}
