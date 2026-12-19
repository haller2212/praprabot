package seraphim.dev.praprabot.telegram;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;
import seraphim.dev.praprabot.admin.AdminCommandHandler;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.confirmation.ConfirmationService;
import seraphim.dev.praprabot.confirmation.PairViewService;
import seraphim.dev.praprabot.confirmation.WithdrawalService;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.MessageService;
import seraphim.dev.praprabot.participant.DeletionService;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantService;
import seraphim.dev.praprabot.participant.ParticipantWizard;
import seraphim.dev.praprabot.preference.PreferenceService;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.RegistrationResult;
import seraphim.dev.praprabot.registration.RegistrationService;
import seraphim.dev.praprabot.report.ReportFlow;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TelegramUpdateHandlerTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Mock
    private UserService users;
    @Mock
    private ParticipantService participantService;
    @Mock
    private ParticipantWizard wizard;
    @Mock
    private ReportFlow reportFlow;
    @Mock
    private RegistrationService registration;
    @Mock
    private PreferenceService preferences;
    @Mock
    private ConfirmationService confirmations;
    @Mock
    private WithdrawalService withdrawalService;
    @Mock
    private DeletionService deletionService;
    @Mock
    private EventService events;
    @Mock
    private PairViewService pairViews;
    @Mock
    private AdminCommandHandler adminCommands;
    @Mock
    private TelegramApi api;
    @Mock
    private ProcessedUpdateRepository processedUpdates;

    private TelegramUpdateHandler handler;
    private User user;
    private Participant participant;

    @BeforeEach
    void setUp() {
        GameProperties gameProperties = new GameProperties();
        gameProperties.setTimezone("UTC");
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        MessageService messages = new MessageService(source);

        handler = new TelegramUpdateHandler(users, participantService, wizard, reportFlow, registration,
                preferences, confirmations, withdrawalService, deletionService, events, pairViews, messages,
                adminCommands, api, processedUpdates, gameProperties, Clock.fixed(NOW, ZoneOffset.UTC));

        user = new User(100L, "alice", "Alice", null, NOW);
        ReflectionTestUtils.setField(user, "id", 1L);

        Region region = new Region("Центральный", NOW);
        ReflectionTestUtils.setField(region, "id", 1L);
        participant = new Participant("Иванова", "Мария", "Петровна", region, "+7 900 000-00-00",
                true, user, user, NOW);
        ReflectionTestUtils.setField(participant, "id", 10L);
    }

    @Test
    void newUserSeesOnlyRegistrationButton() {
        when(users.findOrCreate(any())).thenReturn(user);
        when(participantService.listOwned(user)).thenReturn(List.of());

        handler.handle(messageUpdate(10L, 500L, "/start"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).sendMessage(eq(500L), contains("Молитвенные Друзья"), captor.capture());
        assertThat(callbacks(captor.getValue())).containsExactly("participant_add", "report_start");
    }

    @Test
    void participantAddStartsWizard() {
        when(users.findOrCreate(any())).thenReturn(user);

        handler.handle(callbackUpdate(11L, 500L, "participant_add"));

        verify(wizard).startAdd(user, 500L);
        verify(api).answerCallbackQuery("cb-11", null);
    }

    @Test
    void participantMenuShowsRegistrationAction() {
        when(users.findOrCreate(any())).thenReturn(user);
        when(participantService.findOwned(user, 10L)).thenReturn(Optional.of(participant));
        GameEvent event = event(20L, NOW.plus(Duration.ofDays(2)));
        when(events.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(registration.findParticipant(event, participant)).thenReturn(Optional.empty());
        when(events.findCurrentEvent()).thenReturn(Optional.empty());

        handler.handle(callbackUpdate(12L, 500L, "p_menu:10"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).editMessageText(eq(500L), eq(1L), contains("Иванова"), captor.capture());
        assertThat(callbacks(captor.getValue())).containsExactly("p_register:10", "p_delete:10", "participants_list");
    }

    @Test
    void registrationDetailsShownBeforeConfirmation() {
        when(users.findOrCreate(any())).thenReturn(user);
        when(participantService.findOwned(user, 10L)).thenReturn(Optional.of(participant));
        GameEvent event = event(20L, NOW.plus(Duration.ofDays(2)));
        when(events.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(registration.findParticipant(event, participant)).thenReturn(Optional.empty());

        handler.handle(callbackUpdate(13L, 500L, "p_register:10"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).sendMessage(eq(500L), contains("Начало:"), captor.capture());
        assertThat(callbacks(captor.getValue()))
                .containsExactly("p_register_confirm:10", "p_menu:10");
        verify(registration, never()).register(any());
    }

    @Test
    void registrationConfirmRegistersParticipant() {
        when(users.findOrCreate(any())).thenReturn(user);
        when(participantService.findOwned(user, 10L)).thenReturn(Optional.of(participant));
        GameEvent event = event(20L, NOW.plus(Duration.ofDays(2)));
        EventParticipant entry = new EventParticipant(event, participant, NOW);
        when(registration.register(participant)).thenReturn(new RegistrationResult(event, entry, true));

        handler.handle(callbackUpdate(14L, 500L, "p_register_confirm:10"));

        verify(registration).register(participant);
        verify(api).sendMessage(eq(500L), contains("записан"), any(InlineKeyboardMarkup.class));
        verify(api).answerCallbackQuery("cb-14", null);
    }

    @Test
    void preferencesButtonAppearsOnlyForRegisteredParticipantInPreferencesStage() {
        when(users.findOrCreate(any())).thenReturn(user);
        when(participantService.findOwned(user, 10L)).thenReturn(Optional.of(participant));
        GameEvent event = event(20L, NOW.minus(Duration.ofHours(1)));
        EventParticipant entry = new EventParticipant(event, participant, NOW);
        when(events.findRegistrationOpenEvent()).thenReturn(Optional.empty());
        when(events.findPreferencesEvent()).thenReturn(Optional.of(event));
        when(events.findCurrentEvent()).thenReturn(Optional.empty());
        when(registration.findParticipant(event, participant)).thenReturn(Optional.of(entry));

        handler.handle(callbackUpdate(15L, 500L, "p_menu:10"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).editMessageText(eq(500L), eq(1L), anyString(), captor.capture());
        assertThat(callbacks(captor.getValue()))
                .containsExactly("p_prefs:10", "p_withdraw:10", "p_delete:10", "participants_list");
    }

    @Test
    void ignoresAlreadyProcessedUpdate() {
        when(processedUpdates.existsByUpdateId(16L)).thenReturn(true);

        handler.handle(messageUpdate(16L, 500L, "/start"));

        verifyNoInteractions(users, api);
        verify(processedUpdates, never()).save(any());
    }

    private static List<String> callbacks(InlineKeyboardMarkup keyboard) {
        return keyboard.inlineKeyboard().stream()
                .flatMap(List::stream)
                .map(InlineKeyboardButton::callbackData)
                .toList();
    }

    private static TelegramUpdate messageUpdate(long updateId, long chatId, String text) {
        return new TelegramUpdate(updateId,
                new TelegramMessage(1L, new TelegramChat(chatId, "private"), telegramUser(100L), text), null);
    }

    private static TelegramUpdate callbackUpdate(long updateId, long chatId, String data) {
        TelegramUser from = telegramUser(100L);
        TelegramMessage message = new TelegramMessage(1L, new TelegramChat(chatId, "private"), from, "old");
        return new TelegramUpdate(updateId, null,
                new TelegramCallbackQuery("cb-" + updateId, from, message, data));
    }

    private static TelegramUser telegramUser(long id) {
        return new TelegramUser(id, "user" + id, "First", "Last", false);
    }

    private static GameEvent event(long id, Instant startAt) {
        GameEvent event = GameEvent.schedule(
                EventTimeline.startingAt(startAt), "UTC", EventStatus.ACTIVE, NOW);
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }
}
