package seraphim.dev.praprabot.pair;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PairRestrictionRepository extends JpaRepository<PairRestriction, Long> {

    List<PairRestriction> findByEventId(Long eventId);

    boolean existsByEventIdAndUserLowIdAndUserHighId(Long eventId, Long userLowId, Long userHighId);
}
