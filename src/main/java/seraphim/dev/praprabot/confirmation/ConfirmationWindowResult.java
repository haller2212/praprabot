package seraphim.dev.praprabot.confirmation;

/**
 * Итоги закрытия окна подтверждений в момент start_at + 48 часов.
 */
public record ConfirmationWindowResult(int dissolvedPairs, int participantsWithoutPair) {
}
