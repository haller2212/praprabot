package seraphim.dev.praprabot.matching;

import java.util.List;

public record PrayerMatchingResult(
        List<MatchingEdge> pairs,
        List<Long> unmatchedUserIds,
        PrayerMatchingScore score) {

    public PrayerMatchingResult {
        pairs = List.copyOf(pairs);
        unmatchedUserIds = List.copyOf(unmatchedUserIds);
    }
}
