package seraphim.dev.praprabot.registration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.participant.Participant;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "event_participants",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_event_participants",
                columnNames = {"event_id", "participant_id"}))
@Getter
@Setter
@NoArgsConstructor
public class EventParticipant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private GameEvent event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "participant_id", nullable = false)
    private Participant participant;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ParticipantStatus status;

    /**
     * Временный приоритет текущего условия после отказа второй стороны.
     */
    @Column(name = "temporary_priority", nullable = false)
    private int temporaryPriority;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Момент последнего сохранения предпочтений участником. Null — участник
     * ещё не отправлял предпочтения (в том числе «пустые»).
     */
    @Column(name = "preferences_submitted_at")
    private Instant preferencesSubmittedAt;

    public EventParticipant(GameEvent event, Participant participant, Instant now) {
        this.event = event;
        this.participant = participant;
        this.status = ParticipantStatus.REGISTERED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isRegistered() {
        return status == ParticipantStatus.REGISTERED;
    }

    public void cancel(Instant now) {
        this.status = ParticipantStatus.CANCELLED;
        this.preferencesSubmittedAt = null;
        this.updatedAt = now;
    }

    public void withdraw(Instant now) {
        this.status = ParticipantStatus.WITHDRAWN;
        this.preferencesSubmittedAt = null;
        this.updatedAt = now;
    }

    public void reactivate(Instant now) {
        this.status = ParticipantStatus.REGISTERED;
        this.updatedAt = now;
    }

    public boolean hasSubmittedPreferences() {
        return preferencesSubmittedAt != null;
    }

    public void markPreferencesSubmitted(Instant now) {
        this.preferencesSubmittedAt = now;
        this.updatedAt = now;
    }

    public void free(Instant now) {
        this.status = ParticipantStatus.REGISTERED;
        this.updatedAt = now;
    }

    public void markMatched(Instant now) {
        this.status = ParticipantStatus.MATCHED;
        this.updatedAt = now;
    }

    public void markConfirmed(Instant now) {
        this.status = ParticipantStatus.CONFIRMED;
        this.updatedAt = now;
    }

    public void markWithoutPair(Instant now) {
        this.status = ParticipantStatus.WITHOUT_PAIR;
        this.updatedAt = now;
    }

    public void addTemporaryPriority(Instant now) {
        this.temporaryPriority++;
        this.updatedAt = now;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof EventParticipant participant && id != null && Objects.equals(id, participant.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
