package seraphim.dev.praprabot.common.exception;

public class ParticipantAccessDeniedException extends DomainException {

    public ParticipantAccessDeniedException() {
        super("Этот участник не относится к вашему аккаунту");
    }
}
