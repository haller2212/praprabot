package seraphim.dev.praprabot.event;

import org.springframework.data.jpa.repository.JpaRepository;
import seraphim.dev.praprabot.common.time.EventTask;

import java.util.List;
import java.util.Optional;

public interface EventStageExecutionRepository extends JpaRepository<EventStageExecution, Long> {

    boolean existsByEventIdAndStage(Long eventId, EventTask stage);

    Optional<EventStageExecution> findByEventIdAndStage(Long eventId, EventTask stage);

    List<EventStageExecution> findByEventId(Long eventId);
}
