package seraphim.dev.praprabot.telegram;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Inline-клавиатура Telegram. Одновременно используется как JSON-полезная
 * нагрузка outbox-сообщения.
 */
public record InlineKeyboardMarkup(
        @JsonProperty("inline_keyboard") List<List<InlineKeyboardButton>> inlineKeyboard) {

    public InlineKeyboardMarkup {
        inlineKeyboard = List.copyOf(inlineKeyboard);
    }

    public static InlineKeyboardMarkup of(List<List<InlineKeyboardButton>> rows) {
        return new InlineKeyboardMarkup(rows);
    }
}
