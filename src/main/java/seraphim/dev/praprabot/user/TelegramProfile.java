package seraphim.dev.praprabot.user;

/**
 * Данные профиля из Telegram, необходимые для регистрации в игре.
 */
public record TelegramProfile(long telegramId, String username, String firstName, String lastName) {

    public TelegramProfile {
        if (telegramId <= 0) {
            throw new IllegalArgumentException("telegramId должен быть положительным");
        }
    }
}
