package seraphim.dev.praprabot.admin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.time.EventStage;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.region.RegionService;
import seraphim.dev.praprabot.report.ReportService;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.telegram.TelegramApi;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminCommandHandlerTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Mock
    private AdminService adminService;
    @Mock
    private TelegramApi api;
    @Mock
    private AdministratorService administratorService;
    @Mock
    private RegionService regionService;
    @Mock
    private ReportService reportService;
    @Mock
    private AuditService auditService;
    @Mock
    private UserRepository users;

    private AdminCommandHandler handler;
    private User admin;
    private User regular;

    @BeforeEach
    void setUp() {
        GameProperties gameProperties = new GameProperties();
        gameProperties.setTimezone("UTC");
        handler = new AdminCommandHandler(adminService, administratorService, regionService,
                reportService, auditService, users, api, gameProperties);
        admin = user(1L, 100L, "admin");
        regular = user(2L, 200L, "regular");
    }

    @Test
    void showsMenuForAdminCommand() {
        when(administratorService.isAdmin(admin.getTelegramId())).thenReturn(true);
        handler.handleCommand(admin, 500L, "/admin");

        verify(api).sendMessage(eq(500L), contains("Админ-панель"), any(InlineKeyboardMarkup.class));
    }

    @Test
    void deniesNonAdmin() {
        when(administratorService.isAdmin(regular.getTelegramId())).thenReturn(false);
        handler.handleCallback(regular, 500L, 10L, "admin_status");

        verify(api).sendMessage(eq(500L), contains("Недостаточно прав"), isNull());
        verifyNoInteractions(adminService);
    }

    @Test
    void rendersStatusForAdmin() {
        when(administratorService.isAdmin(admin.getTelegramId())).thenReturn(true);
        AdminEventView view = view();
        when(adminService.currentEvent()).thenReturn(Optional.of(view));

        handler.handleCallback(admin, 500L, 10L, "admin_status");

        verify(api).editMessageText(eq(500L), eq(10L), contains("Событие #10"),
                any(InlineKeyboardMarkup.class));
    }

    @Test
    void cancelsEventAfterConfirmation() {
        when(administratorService.isAdmin(admin.getTelegramId())).thenReturn(true);
        GameEvent cancelled = view().event();
        when(adminService.cancelCurrentEvent()).thenReturn(cancelled);

        handler.handleCallback(admin, 500L, 10L, "admin_cancel_confirm");

        verify(api).editMessageText(eq(500L), eq(10L), contains("отменено"),
                any(InlineKeyboardMarkup.class));
    }

    private AdminEventView view() {
        GameEvent event = GameEvent.schedule(
                EventTimeline.startingAt(NOW.minusSeconds(3600)), "UTC", EventStatus.ACTIVE, NOW);
        ReflectionTestUtils.setField(event, "id", 10L);
        return new AdminEventView(event, EventStage.PREFERENCES, 5, 4, 2, 1, 1, 1, 0);
    }

    private static User user(long id, long telegramId, String username) {
        User user = new User(telegramId, username, "First", "Last", NOW);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
