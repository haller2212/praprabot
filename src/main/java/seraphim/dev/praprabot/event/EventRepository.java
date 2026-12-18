package seraphim.dev.praprabot.event;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<GameEvent, Long> {

    Optional<GameEvent> findFirstByOrderByStartAtDesc();

    List<GameEvent> findTop10ByOrderByStartAtDesc();

    Optional<GameEvent> findByStartAt(Instant startAt);

    boolean existsByStartAt(Instant startAt);

    Optional<GameEvent> findFirstByStartAtLessThanEqualAndEndAtGreaterThanAndStatusNotOrderByStartAtDesc(
            Instant startAt, Instant endAt, EventStatus status);

    Optional<GameEvent> findFirstByRegistrationOpenAtLessThanEqualAndStartAtAfterAndStatusNotOrderByStartAtAsc(
            Instant registrationOpenAt, Instant startAt, EventStatus status);

    /**
     * Событие, у которого сейчас открыто окно предпочтений/списков.
     */
    Optional<GameEvent> findFirstByStartAtLessThanEqualAndStartAtGreaterThanAndStatusNotOrderByStartAtDesc(
            Instant upperStart, Instant lowerStart, EventStatus status);

    List<GameEvent> findByStatusIn(Collection<EventStatus> statuses);

    /**
     * Блокировка строки события для переходов этапов и конкурентных действий.
     */
    /**
     * События, которые ещё актуальны для обработки этапов (не отменённые и
     * завершившиеся не раньше указанного момента).
     */
    @Query("""
            select e from GameEvent e
            where e.status <> :cancelled and e.endAt >= :from
            order by e.startAt
            """)
    List<GameEvent> findRelevant(@Param("from") Instant from, @Param("cancelled") EventStatus cancelled);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from GameEvent e where e.id = :eventId")
    Optional<GameEvent> findByIdForUpdate(@Param("eventId") long eventId);
}
