package seraphim.dev.praprabot.matching;

/**
 * Недокументированная пара участников в каноническом порядке (user1Id &lt; user2Id).
 * Используется для запретов и результата подбора.
 */
public record MatchingEdge(long user1Id, long user2Id) {

    public MatchingEdge {
        if (user1Id <= 0 || user2Id <= 0) {
            throw new IllegalArgumentException("Идентификаторы участников должны быть положительными");
        }
        if (user1Id == user2Id) {
            throw new IllegalArgumentException("Пара не может состоять из одного участника");
        }
        if (user1Id > user2Id) {
            long swap = user1Id;
            user1Id = user2Id;
            user2Id = swap;
        }
    }

    public boolean involves(long userId) {
        return user1Id == userId || user2Id == userId;
    }
}
