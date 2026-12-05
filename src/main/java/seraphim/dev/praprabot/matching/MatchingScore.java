package seraphim.dev.praprabot.matching;

/**
 * Декомпозиция качества решения в лексикографическом порядке ТЗ §6.2.
 */
public record MatchingScore(
        int pairCount,
        int matchedPriorityParticipants,
        int satisfiedPositivePreferences,
        int negativePreferenceHits) {
}
