package seraphim.dev.praprabot.telegram;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Состояние диалога Telegram-пользователя (мастер регистрации, обращения и т.п.).
 */
@Entity
@Table(name = "bot_sessions")
@Getter
@Setter
@NoArgsConstructor
public class BotSession {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false, length = 32)
    private String context;

    @Column(nullable = false, length = 64)
    private String step;

    @Column(length = 4000)
    private String payload;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public BotSession(long userId, String context, String step, String payload, Instant now) {
        this.userId = userId;
        this.context = context;
        this.step = step;
        this.payload = payload;
        this.updatedAt = now;
    }
}
