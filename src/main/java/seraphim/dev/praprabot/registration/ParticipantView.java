package seraphim.dev.praprabot.registration;

/**
 * Участник в том виде, в котором его можно показать другим участникам.
 */
public record ParticipantView(Long participantId, String displayName, String username) {

    public String label() {
        return displayName;
    }
}
