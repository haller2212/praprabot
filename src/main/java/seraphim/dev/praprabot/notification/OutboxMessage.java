package seraphim.dev.praprabot.notification;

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
@Table(name = "outbox_messages",
        uniqueConstraints = @UniqueConstraint(name = "uq_outbox_dedup_key", columnNames = "dedup_key"))
@Getter
@Setter
@NoArgsConstructor
public class OutboxMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "telegram_chat_id", nullable = false)
    private Long telegramChatId;

    @Column(name = "message_type", nullable = false, length = 64)
    private String messageType;

    @Column(nullable = false, length = 16384)
    private String payload;

    @Column(name = "dedup_key", length = 128)
    private String dedupKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private OutboxStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error", length = 2000)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "claim_token", length = 36)
    private String claimToken;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    public static OutboxMessage pending(long telegramChatId, String messageType, String payload,
                                        String dedupKey, Instant now) {
        OutboxMessage message = new OutboxMessage();
        message.telegramChatId = telegramChatId;
        message.messageType = messageType;
        message.payload = payload;
        message.dedupKey = dedupKey;
        message.status = OutboxStatus.PENDING;
        message.attempts = 0;
        message.nextAttemptAt = now;
        message.createdAt = now;
        return message;
    }

    public void requeue(long telegramChatId, String messageType, String payload, Instant now) {
        this.telegramChatId = telegramChatId;
        this.messageType = messageType;
        this.payload = payload;
        this.status = OutboxStatus.PENDING;
        this.attempts = 0;
        this.nextAttemptAt = now;
        this.lastError = null;
        this.sentAt = null;
        this.claimToken = null;
        this.leaseUntil = null;
        this.createdAt = now;
    }

    public void markSent(Instant now) {
        this.status = OutboxStatus.SENT;
        this.sentAt = now;
        this.lastError = null;
        this.nextAttemptAt = now;
        this.claimToken = null;
        this.leaseUntil = null;
    }

    public void markAttemptFailed(String error, Instant nextAttemptAt, int maxAttempts) {
        this.attempts++;
        this.lastError = truncate(error, 2000);
        this.nextAttemptAt = nextAttemptAt;
        this.status = this.attempts >= maxAttempts ? OutboxStatus.FAILED : OutboxStatus.PENDING;
        this.claimToken = null;
        this.leaseUntil = null;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) return value;
        return value.substring(0, maxLength);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        return other instanceof OutboxMessage message && id != null && Objects.equals(id, message.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
