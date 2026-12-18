package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.config.TelegramProperties;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Роли администраторов. Владелец задаётся конфигурацией и при необходимости
 * может назначать суперадминистраторов и администраторов.
 */
@Service
@RequiredArgsConstructor
public class AdministratorService {

    private final AdministratorRepository administrators;
    private final TelegramProperties telegramProperties;
    private final Clock clock;

    @Transactional
    public void bootstrap() {
        Instant now = clock.instant();
        Long ownerId = telegramProperties.getOwnerId();
        if (ownerId != null) {
            upsert(ownerId, AdministratorRole.OWNER, now);
        }
        for (Long adminId : telegramProperties.getAdminIds()) {
            if (ownerId != null && ownerId.equals(adminId)) {
                continue;
            }
            if (administrators.findByTelegramId(adminId).isEmpty()) {
                administrators.save(new Administrator(adminId, AdministratorRole.ADMIN, now));
            }
        }
    }

    @Transactional(readOnly = true)
    public Optional<AdministratorRole> roleOf(long telegramId) {
        return administrators.findByTelegramId(telegramId).map(Administrator::getRole);
    }

    @Transactional(readOnly = true)
    public boolean isAdmin(long telegramId) {
        return roleOf(telegramId).isPresent();
    }

    @Transactional(readOnly = true)
    public boolean isOwner(long telegramId) {
        return roleOf(telegramId).filter(role -> role == AdministratorRole.OWNER).isPresent();
    }

    @Transactional(readOnly = true)
    public boolean isSuperAdmin(long telegramId) {
        return roleOf(telegramId)
                .filter(role -> role == AdministratorRole.OWNER || role == AdministratorRole.SUPERADMIN)
                .isPresent();
    }

    private void upsert(long telegramId, AdministratorRole role, Instant now) {
        administrators.findByTelegramId(telegramId).ifPresentOrElse(admin -> {
            if (admin.getRole() != role) {
                admin.setRole(role);
                admin.setUpdatedAt(now);
            }
        }, () -> administrators.save(new Administrator(telegramId, role, now)));
    }
}
