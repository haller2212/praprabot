package seraphim.dev.praprabot.matching;

/**
 * Направленное предпочтение: sourceUserId предпочитает (или не хочет)
 * попасть в пару с targetUserId.
 */
public record DirectedPreference(long sourceUserId, long targetUserId) {

    public DirectedPreference {
        if (sourceUserId <= 0 || targetUserId <= 0) {
            throw new IllegalArgumentException("Идентификаторы участников должны быть положительными");
        }
        if (sourceUserId == targetUserId) {
            throw new IllegalArgumentException("Предпочтение не может относиться к самому себе");
        }
    }

    public MatchingEdge asPair() {
        return new MatchingEdge(sourceUserId, targetUserId);
    }
}
