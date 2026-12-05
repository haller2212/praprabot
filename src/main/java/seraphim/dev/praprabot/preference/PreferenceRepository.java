package seraphim.dev.praprabot.preference;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PreferenceRepository extends JpaRepository<Preference, Long> {

    List<Preference> findByEventIdAndUserId(Long eventId, Long userId);

    List<Preference> findByEventId(Long eventId);

    /**
     * Массовое удаление, чтобы замена набора предпочтений не конфликтовала с
     * уникальным индексом (Hibernate выполняет вставки раньше удалений при flush).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Preference p where p.eventId = :eventId and p.userId = :userId")
    int deleteAllForParticipant(@Param("eventId") Long eventId, @Param("userId") Long userId);

    long countByEventIdAndUserIdAndValue(Long eventId, Long userId, PreferenceValue value);
}
