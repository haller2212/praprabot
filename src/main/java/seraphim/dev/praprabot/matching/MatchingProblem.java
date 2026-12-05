package seraphim.dev.praprabot.matching;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Вход алгоритма подбора. Все множества необязательны, но не могут быть null.
 */
public record MatchingProblem(
        List<MatchingParticipant> participants,
        Set<DirectedPreference> positivePreferences,
        Set<DirectedPreference> negativePreferences,
        Set<MatchingEdge> forbiddenPairs) {

    public MatchingProblem {
        participants = List.copyOf(Objects.requireNonNull(participants, "participants"));
        positivePreferences = Set.copyOf(
                Objects.requireNonNull(positivePreferences, "positivePreferences"));
        negativePreferences = Set.copyOf(
                Objects.requireNonNull(negativePreferences, "negativePreferences"));
        forbiddenPairs = Set.copyOf(Objects.requireNonNull(forbiddenPairs, "forbiddenPairs"));
    }

    public static MatchingProblem empty() {
        return new MatchingProblem(List.of(), Set.of(), Set.of(), Set.of());
    }
}
