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

@Entity
@Table(name = "preferences",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_preferences",
                columnNames = {"event_id", "participant_id", "target_participant_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Preference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "participant_id", nullable = false)
    private Long participantId;

    @Column(name = "target_participant_id", nullable = false)
    private Long targetParticipantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "preference_value", nullable = false, length = 16)
    private PreferenceValue value;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Preference(Long eventId, Long participantId, Long targetParticipantId, PreferenceValue value, Instant now) {
        this.eventId = eventId;
        this.participantId = participantId;
        this.targetParticipantId = targetParticipantId;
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
