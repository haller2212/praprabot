package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.notification.OutboxService;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Отправляет критические ошибки администраторам. Дедупликация — по сообщению
 * и минуте, чтобы сбой не спамил каждую секунду.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminAlertService {

    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyyMMddHHmm")
            .withZone(ZoneOffset.UTC);

    private final OutboxService outbox;
    private final TelegramProperties telegramProperties;
    private final Clock clock;

    public void alert(String message) {
        if (!telegramProperties.isEnabled() || telegramProperties.getAdminIds().isEmpty()) {
            return;
        }
        String minute = MINUTE.format(clock.instant());
        for (Long adminId : telegramProperties.getAdminIds()) {
            outbox.enqueue(adminId, "ADMIN_ALERT", "⚠️ " + message, null,
                    "admin-alert:" + adminId + ":" + Integer.toHexString(message.hashCode()) + ":" + minute);
        }
        log.warn("Алерт администратору: {}", message);
    }
}
