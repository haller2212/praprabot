package seraphim.dev.praprabot.notification;

import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;

/**
 * Содержимое outbox-сообщения: текст и необязательная inline-клавиатура.
 */
public record OutboxPayload(String text, InlineKeyboardMarkup keyboard) {
}
