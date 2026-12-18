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
import seraphim.dev.praprabot.participant.ParticipantRepository;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PairViewService {

    private final PairRepository pairs;
    private final PairConfirmationRepository confirmations;
    private final ParticipantRepository participants;

    @Transactional(readOnly = true)
    public Optional<PairView> currentPair(long eventId, long participantId) {
        return pairs.findActiveForParticipant(eventId, participantId,
                        List.of(PairStatus.PENDING, PairStatus.CONFIRMED))
                .map(pair -> new PairView(
                        pair,
                        participants.findById(pair.partnerOf(participantId))
                                .map(participant -> participant.shortName())
                                .orElse("участник"),
                        confirmations.findByPairIdAndParticipantId(pair.getId(), participantId)
                                .map(PairConfirmation::getStatus)
                                .orElse(ConfirmationStatus.PENDING)));
    }
}
