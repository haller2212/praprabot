package seraphim.dev.praprabot.confirmation;

import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.pair.Pair;

import java.util.List;

/**
 * Результат ответа участника на предложенную пару.
 *
 * @param confirmed      пара подтверждена обоими участниками
 * @param rematchedPairs новые пары, созданные повторным подбором после отказа
 */
public record ConfirmationOutcome(
        Pair pair,
        GameEvent event,
        boolean confirmed,
        List<Pair> rematchedPairs) {

    public ConfirmationOutcome {
        rematchedPairs = List.copyOf(rematchedPairs);
    }
}
