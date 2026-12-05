package seraphim.dev.praprabot.matching;

/**
 * Участник, доступный для подбора.
 *
 * @param priority приоритет резервного участника с предыдущего события
 */
public record MatchingParticipant(long userId, boolean priority) {

    public MatchingParticipant {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId должен быть положительным");
        }
    }
}
