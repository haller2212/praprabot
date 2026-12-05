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
 * Пара участников события. Участники хранятся в каноническом порядке
 * (user1_id &lt; user2_id), чтобы одна и та же комбинация не дублировалась.
 * Распавшиеся пары не удаляются — это история.
 */
@Entity
@Table(name = "pairs",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_pairs_event_users",
                columnNames = {"event_id", "user1_id", "user2_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Pair {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "user1_id", nullable = false)
    private Long user1Id;

    @Column(name = "user2_id", nullable = false)
    private Long user2Id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private PairStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "dissolved_at")
    private Instant dissolvedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "dissolution_reason", length = 32)
    private DissolutionReason dissolutionReason;

    public static Pair pending(Long eventId, Long firstUserId, Long secondUserId, Instant now) {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(firstUserId, "firstUserId");
        Objects.requireNonNull(secondUserId, "secondUserId");
        if (firstUserId.equals(secondUserId)) {
            throw new IllegalArgumentException("Пара не может состоять из одного участника");
        }
        Pair pair = new Pair();
        pair.eventId = eventId;
        pair.user1Id = Math.min(firstUserId, secondUserId);
        pair.user2Id = Math.max(firstUserId, secondUserId);
        pair.status = PairStatus.PENDING;
        pair.createdAt = now;
        pair.updatedAt = now;
        return pair;
    }

    public boolean involves(Long userId) {
        return userId != null && (userId.equals(user1Id) || userId.equals(user2Id));
    }

    public Long partnerOf(Long userId) {
        if (userId == null) {
            return null;
        }
        if (userId.equals(user1Id)) {
            return user2Id;
        }
        if (userId.equals(user2Id)) {
            return user1Id;
        }
        return null;
    }

    public boolean isActive() {
        return status == PairStatus.PENDING || status == PairStatus.CONFIRMED;
    }

    public boolean isPending() {
        return status == PairStatus.PENDING;
    }

    public boolean isConfirmed() {
        return status == PairStatus.CONFIRMED;
    }

    public void confirm(Instant now) {
        this.status = PairStatus.CONFIRMED;
        this.confirmedAt = now;
        this.updatedAt = now;
    }

    public void dissolve(DissolutionReason reason, Instant now) {
        this.status = PairStatus.DISSOLVED;
        this.dissolutionReason = reason;
        this.dissolvedAt = now;
        this.updatedAt = now;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof Pair pair && id != null && Objects.equals(id, pair.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
