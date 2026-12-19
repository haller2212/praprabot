package seraphim.dev.praprabot.participant;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ParticipantRepository extends JpaRepository<Participant, Long> {

    Optional<Participant> findByIdAndDeletedAtIsNull(Long id);

    List<Participant> findByRepresentativeIdAndDeletedAtIsNullOrderByLastNameAscFirstNameAsc(Long representativeId);

    List<Participant> findByRepresentativeIdOrderByCreatedAtAsc(Long representativeId);

    List<Participant> findByLastNameIgnoreCaseAndFirstNameIgnoreCaseAndDeletedAtIsNull(
            String lastName, String firstName);

    List<Participant> findByDeletedAtIsNullOrderByLastNameAscFirstNameAsc();

    long countByRegionId(Long regionId);

    List<Participant> findByDeletionDueAtLessThanEqualAndDeletedAtIsNull(Instant now);
}
