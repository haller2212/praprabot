package seraphim.dev.praprabot.matching;

import seraphim.dev.praprabot.pair.Pair;

import java.util.List;

/**
 * Итог запуска подбора: созданные пары и число участников, оставшихся без пары.
 */
public record PairingResult(List<Pair> createdPairs, int unmatchedParticipants) {

    public PairingResult {
        createdPairs = List.copyOf(createdPairs);
    }
}
