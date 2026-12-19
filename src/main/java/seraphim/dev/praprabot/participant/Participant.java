package seraphim.dev.praprabot.participant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.user.User;

import java.time.Instant;

/**
 * Реальный участник. Может быть привязан к собственному Telegram-аккаунту
 * или управляться представителем.
 */
@Entity
@Table(name = "participants")
@Getter
@Setter
@NoArgsConstructor
public class Participant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "last_name", nullable = false, length = 128)
    private String lastName;

    @Column(name = "first_name", nullable = false, length = 128)
    private String firstName;

    @Column(name = "middle_name", length = 128)
    private String middleName;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "region_id", nullable = false)
    private Region region;

    @Column(nullable = false, length = 1000)
    private String contact;

    @Column(name = "cross_region_consent", nullable = false)
    private boolean crossRegionConsent;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "representative_user_id", nullable = false)
    private User representative;

    /**
     * Собственный Telegram-аккаунт участника; null, если участие идёт через представителя.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "telegram_user_id")
    private User telegramAccount;

    @Column(name = "distinguishing_note", length = 255)
    private String distinguishingNote;

    @Column(name = "waiting_priority", nullable = false)
    private int waitingPriority;

    @Column(name = "missed_conditions", nullable = false)
    private int missedConditions;

    @Column(name = "deletion_requested_at")
    private Instant deletionRequestedAt;

    @Column(name = "deletion_due_at")
    private Instant deletionDueAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Participant(String lastName, String firstName, String middleName, Region region,
                       String contact, boolean crossRegionConsent, User representative,
                       User telegramAccount, Instant now) {
        this.lastName = lastName;
        this.firstName = firstName;
        this.middleName = middleName;
        this.region = region;
        this.contact = contact;
        this.crossRegionConsent = crossRegionConsent;
        this.representative = representative;
        this.telegramAccount = telegramAccount;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String fullName() {
        String name = lastName + " " + firstName;
        if (middleName != null && !middleName.isBlank()) {
            name += " " + middleName;
        }
        return name;
    }

    public String shortName() {
        return firstName + " " + lastName;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isRepresented() {
        return telegramAccount == null;
    }

    public void increaseWaitingPriority(Instant now) {
        this.waitingPriority++;
        this.updatedAt = now;
    }

    public void resetWaitingPriority(Instant now) {
        this.waitingPriority = 0;
        this.updatedAt = now;
    }

    public boolean hasDeletionRequest() {
        return deletionRequestedAt != null;
    }

    public void requestDeletion(Instant now, Instant dueAt) {
        this.deletionRequestedAt = now;
        this.deletionDueAt = dueAt;
        this.updatedAt = now;
    }

    public void cancelDeletionRequest(Instant now) {
        this.deletionRequestedAt = null;
        this.deletionDueAt = null;
        this.updatedAt = now;
    }

    /**
     * Обезличивает карточку участника. История пар, регистраций, обращений и
     * аудита сохраняется в техническом/обезличенном виде для целостности данных.
     */
    public void anonymize(Instant now) {
        this.lastName = "Удалённый";
        this.firstName = "участник";
        this.middleName = null;
        this.contact = "—";
        this.distinguishingNote = null;
        this.crossRegionConsent = false;
        this.telegramAccount = null;
        this.waitingPriority = 0;
        this.missedConditions = 0;
        this.deletionRequestedAt = null;
        this.deletionDueAt = null;
        this.deletedAt = now;
        this.updatedAt = now;
    }

    public void increaseMissedConditions(Instant now) {
        this.missedConditions++;
        this.updatedAt = now;
    }

    public void resetMissedConditions(Instant now) {
        this.missedConditions = 0;
        this.updatedAt = now;
    }
}
