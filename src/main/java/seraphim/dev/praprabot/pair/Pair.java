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

@Entity
@Table(name = "pairs",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_pairs_event_participants",
                columnNames = {"event_id", "participant1_id", "participant2_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Pair {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "participant1_id", nullable = false)
    private Long participant1Id;

    @Column(name = "participant2_id", nullable = false)
    private Long participant2Id;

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

    public static Pair pending(Long eventId, Long firstParticipantId, Long secondParticipantId, Instant now) {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(firstParticipantId, "firstParticipantId");
        Objects.requireNonNull(secondParticipantId, "secondParticipantId");
        if (firstParticipantId.equals(secondParticipantId)) {
            throw new IllegalArgumentException("Пара не может состоять из одного участника");
        }
        Pair pair = new Pair();
        pair.eventId = eventId;
        pair.participant1Id = Math.min(firstParticipantId, secondParticipantId);
        pair.participant2Id = Math.max(firstParticipantId, secondParticipantId);
        pair.status = PairStatus.PENDING;
        pair.createdAt = now;
        pair.updatedAt = now;
        return pair;
    }

    public boolean involves(Long participantId) {
        return participantId != null
                && (participantId.equals(participant1Id) || participantId.equals(participant2Id));
    }

    public Long partnerOf(Long participantId) {
        if (participantId == null) {
            return null;
        }
        if (participantId.equals(participant1Id)) {
            return participant2Id;
        }
        if (participantId.equals(participant2Id)) {
            return participant1Id;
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
