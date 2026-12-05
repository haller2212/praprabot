package seraphim.dev.praprabot.admin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.notification.OutboxService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AdminAlertServiceTest {

    @Mock
    private OutboxService outbox;

    @Test
    void sendsAlertToEveryAdmin() {
        TelegramProperties properties = new TelegramProperties();
        properties.setEnabled(true);
        properties.setAdminIds(List.of(1L, 2L));
        AdminAlertService service = new AdminAlertService(
                outbox, properties, Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC));

        service.alert("база недоступна");

        verify(outbox).enqueue(eq(1L), eq("ADMIN_ALERT"), contains("база недоступна"), isNull(),
                contains("admin-alert:1:"));
        verify(outbox).enqueue(eq(2L), eq("ADMIN_ALERT"), contains("база недоступна"), isNull(),
                contains("admin-alert:2:"));
    }

    @Test
    void doesNothingWhenTelegramDisabled() {
        TelegramProperties properties = new TelegramProperties();
        properties.setEnabled(false);
        properties.setAdminIds(List.of(1L));
        AdminAlertService service = new AdminAlertService(
                outbox, properties, Clock.fixed(Instant.now(), ZoneOffset.UTC));

        service.alert("ошибка");

        verifyNoInteractions(outbox);
    }
}
