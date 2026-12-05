package seraphim.dev.praprabot.common.exception;

import seraphim.dev.praprabot.preference.PreferenceValue;

public class PreferenceLimitExceededException extends DomainException {

    public PreferenceLimitExceededException(PreferenceValue type, int max) {
        super("Превышен лимит предпочтений (" + (type == PreferenceValue.POSITIVE ? "положительных" : "отрицательных")
                + "): не более " + max);
    }
}
