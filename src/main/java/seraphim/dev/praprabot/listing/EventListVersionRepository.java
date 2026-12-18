package seraphim.dev.praprabot.listing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EventListVersionRepository extends JpaRepository<EventListVersion, Long> {

    List<EventListVersion> findByEventIdOrderByVersionDesc(Long eventId);

    Optional<EventListVersion> findTopByEventIdOrderByVersionDesc(Long eventId);
}
