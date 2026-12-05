package seraphim.dev.praprabot.confirmation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.pair.ConfirmationStatus;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.user.UserRepository;

import java.util.List;
import java.util.Optional;

/**
 * Только чтение состояния пары для интерфейса бота.
 */
@Service
@RequiredArgsConstructor
public class PairViewService {

    private final PairRepository pairs;
    private final PairConfirmationRepository confirmations;
    private final UserRepository users;

    @Transactional(readOnly = true)
    public Optional<PairView> currentPair(long eventId, long userId) {
        return pairs.findActiveForUser(eventId, userId, List.of(PairStatus.PENDING, PairStatus.CONFIRMED))
                .map(pair -> new PairView(
                        pair,
                        users.findById(pair.partnerOf(userId))
                                .map(user -> user.displayName())
                                .orElse("участник"),
                        confirmations.findByPairIdAndUserId(pair.getId(), userId)
                                .map(PairConfirmation::getStatus)
                                .orElse(ConfirmationStatus.PENDING)));
    }
}
