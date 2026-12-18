package seraphim.dev.praprabot.admin;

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

@Entity
@Table(name = "administrators",
        uniqueConstraints = @UniqueConstraint(name = "uq_administrators_telegram_id", columnNames = "telegram_id"))
@Getter
@Setter
@NoArgsConstructor
public class Administrator {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "telegram_id", nullable = false)
    private Long telegramId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AdministratorRole role;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Administrator(long telegramId, AdministratorRole role, Instant now) {
        this.telegramId = telegramId;
        this.role = role;
        this.createdAt = now;
        this.updatedAt = now;
    }
}
