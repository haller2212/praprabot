package seraphim.dev.praprabot.event;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<GameEvent, Long> {

    Optional<GameEvent> findFirstByOrderByStartAtDesc();

    Optional<GameEvent> findByStartAt(Instant startAt);

    boolean existsByStartAt(Instant startAt);

    Optional<GameEvent> findFirstByStartAtLessThanEqualAndEndAtGreaterThanAndStatusNotOrderByStartAtDesc(
            Instant startAt, Instant endAt, EventStatus status);

    Optional<GameEvent> findFirstByRegistrationOpenAtLessThanEqualAndStartAtAfterAndStatusNotOrderByStartAtAsc(
            Instant registrationOpenAt, Instant startAt, EventStatus status);

    List<GameEvent> findByStatusIn(Collection<EventStatus> statuses);
}
