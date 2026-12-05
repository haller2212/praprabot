package seraphim.dev.praprabot.event;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import seraphim.dev.praprabot.common.time.EventTask;

import java.time.Instant;
import java.util.Objects;

/**
 * Факт выполнения временного этапа события. Уникальность (event_id, stage)
 * гарантирует, что задача не будет выполнена повторно после рестарта.
 */
@Entity
@Table(name = "event_stage_executions",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_event_stage_executions",
                columnNames = {"event_id", "stage"}))
@Getter
@Setter
@NoArgsConstructor
public class EventStageExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, length = 64)
    private EventTask stage;

    @Column(name = "executed_at", nullable = false)
    private Instant executedAt;

    public static EventStageExecution done(Long eventId, EventTask stage, Instant now) {
        EventStageExecution execution = new EventStageExecution();
        execution.eventId = eventId;
        execution.stage = stage;
        execution.executedAt = now;
        return execution;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof EventStageExecution execution
                && id != null
                && Objects.equals(id, execution.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
