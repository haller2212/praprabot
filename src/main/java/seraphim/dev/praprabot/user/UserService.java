package seraphim.dev.praprabot.user;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import seraphim.dev.praprabot.common.exception.UserNotFoundException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository users;
    private final Clock clock;

    /**
     * Создаёт пользователя или обновляет его профиль из Telegram.
     */
    @Transactional
    public User findOrCreate(TelegramProfile profile) {
        Instant now = clock.instant();
        return users.findByTelegramId(profile.telegramId())
                .map(existing -> {
                    existing.updateProfile(profile.username(), profile.firstName(), profile.lastName(), now);
                    return existing;
                })
                .orElseGet(() -> users.save(new User(
                        profile.telegramId(),
                        profile.username(),
                        profile.firstName(),
                        profile.lastName(),
                        now)));
    }

    @Transactional(readOnly = true)
    public User getByTelegramId(long telegramId) {
        return users.findByTelegramId(telegramId)
                .orElseThrow(() -> new UserNotFoundException(telegramId));
    }
}
