package seraphim.dev.praprabot.matching;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public record PrayerMatchingProblem(
        List<PrayerMatchingParticipant> participants,
        Set<DirectedPreference> positivePreferences,
        Set<DirectedPreference> negativePreferences,
        Set<MatchingEdge> forbiddenPairs,
        Map<MatchingEdge, Integer> pastPairCounts,
        boolean crossRegionEnabled,
        MatchingWeights weights) {

    public PrayerMatchingProblem {
        participants = List.copyOf(Objects.requireNonNull(participants, "participants"));
        positivePreferences = Set.copyOf(Objects.requireNonNull(positivePreferences, "positivePreferences"));
        negativePreferences = Set.copyOf(Objects.requireNonNull(negativePreferences, "negativePreferences"));
        forbiddenPairs = Set.copyOf(Objects.requireNonNull(forbiddenPairs, "forbiddenPairs"));
        pastPairCounts = Map.copyOf(Objects.requireNonNull(pastPairCounts, "pastPairCounts"));
        Objects.requireNonNull(weights, "weights");
    }
}
