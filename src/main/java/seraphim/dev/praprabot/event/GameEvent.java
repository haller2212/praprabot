package seraphim.dev.praprabot.event;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import seraphim.dev.praprabot.common.time.EventStage;
import seraphim.dev.praprabot.common.time.EventTimeline;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "events")
@Getter
@Setter
@NoArgsConstructor
public class GameEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(name = "registration_open_at", nullable = false)
    private Instant registrationOpenAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private EventStatus status;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Column(name = "cross_region_enabled", nullable = false)
    private boolean crossRegionEnabled = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static GameEvent schedule(EventTimeline timeline, String timezone, EventStatus status, Instant now) {
        GameEvent event = new GameEvent();
        event.startAt = timeline.startAt();
        event.endAt = timeline.endAt();
        event.registrationOpenAt = timeline.registrationOpenAt();
        event.timezone = timezone;
        event.status = status;
        event.crossRegionEnabled = true;
        event.createdAt = now;
        event.updatedAt = now;
        return event;
    }

    public EventTimeline timeline() {
        return new EventTimeline(startAt, endAt, registrationOpenAt);
    }

    public EventStage stageAt(Instant now) {
        return timeline().stageAt(now);
    }

    public boolean isCancelled() {
        return status == EventStatus.CANCELLED;
    }

    public void markActive(Instant now) {
        this.status = EventStatus.ACTIVE;
        this.updatedAt = now;
    }

    public void markFinished(Instant now) {
        this.status = EventStatus.FINISHED;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        this.status = EventStatus.CANCELLED;
        this.updatedAt = now;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof GameEvent event && id != null && Objects.equals(id, event.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
