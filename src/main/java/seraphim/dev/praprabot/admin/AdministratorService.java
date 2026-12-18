package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Роли администраторов. Владелец задаётся конфигурацией и управляет
 * суперадминистраторами и администраторами.
 */
@Service
@RequiredArgsConstructor
public class AdministratorService {

    private final AdministratorRepository administrators;
    private final TelegramProperties telegramProperties;
    private final AuditService audit;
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

    @Transactional(readOnly = true)
    public List<Administrator> list() {
        return administrators.findAll().stream()
                .sorted(Comparator.comparing(Administrator::getRole)
                        .thenComparing(Administrator::getTelegramId))
                .toList();
    }

    @Transactional
    public Administrator assign(long telegramId, AdministratorRole role, User actor) {
        requireOwner(actor);
        if (role == AdministratorRole.OWNER) {
            throw new DomainException("Владелец задаётся только конфигурацией.");
        }
        Instant now = clock.instant();
        Administrator administrator = administrators.findByTelegramId(telegramId).orElse(null);
        if (administrator != null && administrator.getRole() == AdministratorRole.OWNER) {
            throw new DomainException("Нельзя менять роль владельца.");
        }
        Administrator saved;
        if (administrator == null) {
            saved = administrators.save(new Administrator(telegramId, role, now));
        } else {
            administrator.setRole(role);
            administrator.setUpdatedAt(now);
            saved = administrators.save(administrator);
        }
        audit.log(actor.getId(), "ADMIN_ROLE_ASSIGNED", "ADMINISTRATOR", telegramId,
                "role=" + role);
        return saved;
    }

    @Transactional
    public void revoke(long telegramId, User actor) {
        requireOwner(actor);
        Administrator administrator = administrators.findByTelegramId(telegramId)
                .orElseThrow(() -> new DomainException("Администратор не найден."));
        if (administrator.getRole() == AdministratorRole.OWNER) {
            throw new DomainException("Владельца нельзя снять.");
        }
        if (administrator.getTelegramId().equals(actor.getTelegramId())) {
            throw new DomainException("Нельзя снять себя.");
        }
        administrators.delete(administrator);
        audit.log(actor.getId(), "ADMIN_ROLE_REVOKED", "ADMINISTRATOR", telegramId, null);
    }

    private void requireOwner(User actor) {
        if (!isOwner(actor.getTelegramId())) {
            throw new DomainException("Только владелец может управлять администраторами.");
        }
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
