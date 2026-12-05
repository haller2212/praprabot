package seraphim.dev.praprabot.preference;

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

import java.time.Instant;
import java.util.Objects;

/**
 * Мягкое предпочтение участника относительно другого участника события.
 */
@Entity
@Table(name = "preferences",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_preferences",
                columnNames = {"event_id", "user_id", "target_user_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Preference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "target_user_id", nullable = false)
    private Long targetUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "preference_value", nullable = false, length = 16)
    private PreferenceValue value;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Preference(Long eventId, Long userId, Long targetUserId, PreferenceValue value, Instant now) {
        this.eventId = eventId;
        this.userId = userId;
        this.targetUserId = targetUserId;
        this.value = value;
        this.createdAt = now;
        this.updatedAt = now;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof Preference preference && id != null && Objects.equals(id, preference.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
