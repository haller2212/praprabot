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
@Table(name = "pair_confirmations",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_pair_confirmations",
                columnNames = {"pair_id", "participant_id"}))
@Getter
@Setter
@NoArgsConstructor
public class PairConfirmation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "pair_id", nullable = false)
    private Long pairId;

    @Column(name = "participant_id", nullable = false)
    private Long participantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ConfirmationStatus status;

    @Column(name = "responded_at")
    private Instant respondedAt;

    public static PairConfirmation pending(Long pairId, Long participantId) {
        PairConfirmation confirmation = new PairConfirmation();
        confirmation.pairId = pairId;
        confirmation.participantId = participantId;
        confirmation.status = ConfirmationStatus.PENDING;
        return confirmation;
    }

    public void accept(Instant now) {
        this.status = ConfirmationStatus.ACCEPTED;
        this.respondedAt = now;
    }

    public void decline(Instant now) {
        this.status = ConfirmationStatus.DECLINED;
        this.respondedAt = now;
    }

    public boolean isPending() {
        return status == ConfirmationStatus.PENDING;
    }

    public boolean isAccepted() {
        return status == ConfirmationStatus.ACCEPTED;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof PairConfirmation confirmation && id != null && Objects.equals(id, confirmation.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
