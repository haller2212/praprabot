package seraphim.dev.praprabot.listing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EventListEntryRepository extends JpaRepository<EventListEntry, Long> {

    List<EventListEntry> findByListVersionIdOrderByNumberAsc(Long listVersionId);

    Optional<EventListEntry> findByListVersionIdAndParticipantId(Long listVersionId, Long participantId);

    Optional<EventListEntry> findByListVersionIdAndNumber(Long listVersionId, int number);
}
