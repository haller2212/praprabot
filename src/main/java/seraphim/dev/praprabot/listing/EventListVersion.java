package seraphim.dev.praprabot.listing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "event_list_versions",
        uniqueConstraints = @UniqueConstraint(name = "uq_event_list_versions", columnNames = {"event_id", "version"}))
@Getter
@Setter
@NoArgsConstructor
public class EventListVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(nullable = false)
    private int version;

    @Column(nullable = false, length = 64)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public EventListVersion(long eventId, int version, String reason, Instant now) {
        this.eventId = eventId;
        this.version = version;
        this.reason = reason;
        this.createdAt = now;
    }
}
