package seraphim.dev.praprabot.registration;

import seraphim.dev.praprabot.event.GameEvent;

/**
 * Результат изменения регистрации.
 *
 * @param changed {@code false}, если действие было идемпотентным повтором
 */
public record RegistrationResult(GameEvent event, EventParticipant participant, boolean changed) {
}
