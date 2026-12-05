package seraphim.dev.praprabot.preference;

import seraphim.dev.praprabot.event.GameEvent;

import java.util.Set;

/**
 * Полный набор предпочтений участника на событие.
 */
public record PreferenceSummary(GameEvent event, Set<Long> positiveTargets, Set<Long> negativeTargets) {

    public PreferenceSummary {
        positiveTargets = positiveTargets == null ? Set.of() : Set.copyOf(positiveTargets);
        negativeTargets = negativeTargets == null ? Set.of() : Set.copyOf(negativeTargets);
    }

    public int positiveCount() {
        return positiveTargets.size();
    }

    public int negativeCount() {
        return negativeTargets.size();
    }
}
