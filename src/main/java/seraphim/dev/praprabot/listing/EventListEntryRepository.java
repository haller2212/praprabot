package seraphim.dev.praprabot.listing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EventListEntryRepository extends JpaRepository<EventListEntry, Long> {

    List<EventListEntry> findByListVersionIdOrderByViewerParticipantIdAscNumberAsc(Long listVersionId);
}
