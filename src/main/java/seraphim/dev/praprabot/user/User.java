package seraphim.dev.praprabot.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "telegram_id", nullable = false, unique = true)
    private Long telegramId;

    @Column(length = 64)
    private String username;

    @Column(name = "first_name", length = 255)
    private String firstName;

    @Column(name = "last_name", length = 255)
    private String lastName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public User(long telegramId, String username, String firstName, String lastName, Instant now) {
        this.telegramId = telegramId;
        this.username = normalize(username);
        this.firstName = normalize(firstName);
        this.lastName = normalize(lastName);
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateProfile(String username, String firstName, String lastName, Instant now) {
        this.username = normalize(username);
        this.firstName = normalize(firstName);
        this.lastName = normalize(lastName);
        this.updatedAt = now;
    }

    /**
     * Имя для показа другим участникам: username, иначе имя и фамилия.
     */
    public String displayName() {
        if (username != null && !username.isBlank()) {
            return "@" + username;
        }
        String name = ((firstName == null ? "" : firstName) + " " + (lastName == null ? "" : lastName)).trim();
        return name.isEmpty() ? "Участник" : name;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof User user && id != null && Objects.equals(id, user.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
