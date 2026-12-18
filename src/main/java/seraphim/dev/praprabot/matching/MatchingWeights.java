package seraphim.dev.praprabot.matching;

/**
 * Веса качества пары для алгоритма v2. Регион и количество пар обрабатываются
 * отдельно как доминирующие критерии.
 */
public record MatchingWeights(
        long mutualWant,
        long oneSidedWant,
        long mutualAvoid,
        long oneSidedAvoid,
        long repeatPair,
        long repeatExtra,
        long newcomerMixed,
        long waitingPriority,
        long temporaryPriority) {

    public static MatchingWeights defaults() {
        return new MatchingWeights(100, 40, 120, 60, 80, 40, 50, 60, 80);
    }
}
