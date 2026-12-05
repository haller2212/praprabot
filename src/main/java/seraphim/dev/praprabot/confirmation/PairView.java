package seraphim.dev.praprabot.confirmation;

import seraphim.dev.praprabot.pair.ConfirmationStatus;
import seraphim.dev.praprabot.pair.Pair;

/**
 * Текущая пара участника в удобном для интерфейса виде.
 */
public record PairView(Pair pair, String partnerName, ConfirmationStatus myStatus) {

    public boolean confirmed() {
        return pair.isConfirmed();
    }
}
