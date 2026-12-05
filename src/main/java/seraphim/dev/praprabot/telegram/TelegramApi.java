package seraphim.dev.praprabot.telegram;

import java.time.Duration;
import java.util.List;

/**
 * Минимальный набор методов Bot API, нужный приложению. Реализация изолирует
 * бизнес-логику от HTTP и позволяет подменять транспорт в тестах.
 */
public interface TelegramApi {

    List<TelegramUpdate> getUpdates(long offset, Duration timeout);

    void sendMessage(long chatId, String text, InlineKeyboardMarkup keyboard);

    void answerCallbackQuery(String callbackQueryId, String text);

    void editMessageText(long chatId, long messageId, String text, InlineKeyboardMarkup keyboard);
}
