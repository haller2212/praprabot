package seraphim.dev.praprabot.pair;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PairConfirmationRepository extends JpaRepository<PairConfirmation, Long> {

    List<PairConfirmation> findByPairId(Long pairId);

    Optional<PairConfirmation> findByPairIdAndParticipantId(Long pairId, Long participantId);
}
