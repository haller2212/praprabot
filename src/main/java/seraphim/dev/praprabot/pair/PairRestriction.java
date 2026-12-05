package seraphim.dev.praprabot.pair;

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
 * Взаимный жёсткий запрет на пару в рамках события. Хранится в каноническом
 * порядке участников.
 */
@Entity
@Table(name = "pair_restrictions",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_pair_restrictions",
                columnNames = {"event_id", "user_low_id", "user_high_id"}))
@Getter
@Setter
@NoArgsConstructor
public class PairRestriction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "user_low_id", nullable = false)
    private Long userLowId;

    @Column(name = "user_high_id", nullable = false)
    private Long userHighId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private RestrictionReason reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public static PairRestriction between(Long eventId, Long firstUserId, Long secondUserId,
                                         RestrictionReason reason, Instant now) {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(firstUserId, "firstUserId");
        Objects.requireNonNull(secondUserId, "secondUserId");
        if (firstUserId.equals(secondUserId)) {
            throw new IllegalArgumentException("Запрет не может относиться к одному участнику");
        }
        PairRestriction restriction = new PairRestriction();
        restriction.eventId = eventId;
        restriction.userLowId = Math.min(firstUserId, secondUserId);
        restriction.userHighId = Math.max(firstUserId, secondUserId);
        restriction.reason = reason;
        restriction.createdAt = now;
        return restriction;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof PairRestriction restriction
                && id != null
                && Objects.equals(id, restriction.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
