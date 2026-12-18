package seraphim.dev.praprabot.pair;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PairRepository extends JpaRepository<Pair, Long> {

    List<Pair> findByEventIdOrderById(Long eventId);

    List<Pair> findByStatusOrderById(PairStatus status);

    List<Pair> findByEventIdAndStatusIn(Long eventId, Collection<PairStatus> statuses);

    long countByEventIdAndStatus(Long eventId, PairStatus status);

    @Query("""
            select p from Pair p
            where p.eventId = :eventId and p.status in :statuses
              and (p.participant1Id = :participantId or p.participant2Id = :participantId)
            """)
    Optional<Pair> findActiveForParticipant(
            @Param("eventId") Long eventId,
            @Param("participantId") Long participantId,
            @Param("statuses") Collection<PairStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Pair p where p.id = :pairId")
    Optional<Pair> findByIdForUpdate(@Param("pairId") Long pairId);

}
