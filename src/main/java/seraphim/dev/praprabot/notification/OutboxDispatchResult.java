package seraphim.dev.praprabot.notification;

/**
 * Итоги одной попытки разбора outbox.
 */
public record OutboxDispatchResult(int sent, int failed, int skipped) {
}
