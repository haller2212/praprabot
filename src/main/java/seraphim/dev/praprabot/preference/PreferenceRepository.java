package seraphim.dev.praprabot.preference;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PreferenceRepository extends JpaRepository<Preference, Long> {

    List<Preference> findByEventIdAndParticipantId(Long eventId, Long participantId);

    List<Preference> findByEventId(Long eventId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Preference p where p.eventId = :eventId and p.participantId = :participantId")
    int deleteAllForParticipant(@Param("eventId") Long eventId, @Param("participantId") Long participantId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Preference p where p.participantId = :participantId "
            + "or p.targetParticipantId = :participantId")
    int deleteAllInvolving(@Param("participantId") Long participantId);

    long countByEventIdAndParticipantIdAndValue(Long eventId, Long participantId, PreferenceValue value);
}
