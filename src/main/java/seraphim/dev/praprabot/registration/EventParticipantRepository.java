package seraphim.dev.praprabot.registration;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface EventParticipantRepository extends JpaRepository<EventParticipant, Long> {

    Optional<EventParticipant> findByEventIdAndUserId(Long eventId, Long userId);

    List<EventParticipant> findByEventIdAndStatus(Long eventId, ParticipantStatus status);

    List<EventParticipant> findByEventIdAndStatusIn(Long eventId, Collection<ParticipantStatus> statuses);

    long countByEventIdAndStatus(Long eventId, ParticipantStatus status);

    @Query("""
            select p.user.id from EventParticipant p
            where p.event.id = :eventId and p.status = :status
            """)
    List<Long> findUserIdsByEventIdAndStatus(
            @Param("eventId") Long eventId,
            @Param("status") ParticipantStatus status);

    @Query("""
            select p from EventParticipant p
            join fetch p.user
            where p.event.id = :eventId and p.status in :statuses
            order by p.createdAt, p.id
            """)
    List<EventParticipant> findWithUserByEventIdAndStatusIn(
            @Param("eventId") Long eventId,
            @Param("statuses") Collection<ParticipantStatus> statuses);
}
