package seraphim.dev.praprabot.registration;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface EventParticipantRepository extends JpaRepository<EventParticipant, Long> {

    Optional<EventParticipant> findByEventIdAndParticipantId(Long eventId, Long participantId);

    List<EventParticipant> findByEventIdAndStatus(Long eventId, ParticipantStatus status);

    List<EventParticipant> findByEventIdAndStatusIn(Long eventId, Collection<ParticipantStatus> statuses);

    List<EventParticipant> findByParticipantIdAndStatusIn(Long participantId, Collection<ParticipantStatus> statuses);

    long countByEventIdAndStatus(Long eventId, ParticipantStatus status);

    @Query("""
            select p.participant.id from EventParticipant p
            where p.event.id = :eventId and p.status = :status
            """)
    List<Long> findParticipantIdsByEventIdAndStatus(
            @Param("eventId") Long eventId,
            @Param("status") ParticipantStatus status);

    @Query("""
            select p from EventParticipant p
            join fetch p.participant
            where p.event.id = :eventId and p.status in :statuses
            order by p.createdAt, p.id
            """)
    List<EventParticipant> findWithParticipantByEventIdAndStatusIn(
            @Param("eventId") Long eventId,
            @Param("statuses") Collection<ParticipantStatus> statuses);

    @Query("""
            select p from EventParticipant p
            where p.event.id = :eventId and p.status in :statuses
            """)
    List<EventParticipant> findByEventIdAndStatusInWithParticipant(
            @Param("eventId") Long eventId,
            @Param("statuses") Collection<ParticipantStatus> statuses);
}
