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
 * Идемпотентность обработки Telegram updates: один update_id обрабатывается один раз.
 */
@Entity
@Table(name = "processed_updates")
@Getter
@Setter
@NoArgsConstructor
public class ProcessedUpdate {

    @Id
    @Column(name = "update_id")
    private Long updateId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    public ProcessedUpdate(long updateId, Instant processedAt) {
        this.updateId = updateId;
        this.processedAt = processedAt;
    }
}
