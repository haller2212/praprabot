package seraphim.dev.praprabot.matching;

import java.util.List;

/**
 * Результат подбора: сформированные пары, участники без пары и метрики решения.
 */
public record MatchingResult(List<MatchingEdge> pairs, List<Long> unmatchedUserIds, MatchingScore score) {

    public MatchingResult {
        pairs = List.copyOf(pairs);
        unmatchedUserIds = List.copyOf(unmatchedUserIds);
    }
}
