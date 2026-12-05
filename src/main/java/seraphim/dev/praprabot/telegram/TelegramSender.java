package seraphim.dev.praprabot.telegram;

/**
 * Отправка сообщений в Telegram. Реализация на Bot API добавляется на этапе M7;
 * бизнес-логика зависит только от этого интерфейса.
 */
public interface TelegramSender {

    void sendMessage(long chatId, String text, InlineKeyboardMarkup keyboard);
}
