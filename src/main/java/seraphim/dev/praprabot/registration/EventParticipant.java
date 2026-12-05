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
import seraphim.dev.praprabot.user.User;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "event_participants",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_event_participants",
                columnNames = {"event_id", "user_id"}))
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
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ParticipantStatus status;

    @Column(nullable = false)
    private boolean priority;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority_source", length = 32)
    private PrioritySource prioritySource;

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

    public EventParticipant(GameEvent event, User user, PrioritySource prioritySource, Instant now) {
        this.event = event;
        this.user = user;
        this.status = ParticipantStatus.REGISTERED;
        this.priority = prioritySource != null;
        this.prioritySource = prioritySource;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isRegistered() {
        return status == ParticipantStatus.REGISTERED;
    }

    public void cancel(Instant now) {
        this.status = ParticipantStatus.CANCELLED;
        this.priority = false;
        this.prioritySource = null;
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

    /**
     * Возвращает участника в пул свободных после роспуска пары.
     */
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

    /**
     * Участник остался без пары к дедлайну: получает приоритет на следующее событие.
     */
    public void markWithoutPair(Instant now) {
        this.status = ParticipantStatus.WITHOUT_PAIR;
        this.priority = true;
        this.prioritySource = PrioritySource.WITHOUT_PAIR_AT_DEADLINE;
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
