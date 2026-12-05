package seraphim.dev.praprabot.common.exception;

public class PreferencesClosedException extends DomainException {

    public PreferencesClosedException() {
        super("Изменение предпочтений сейчас недоступно");
    }
}
