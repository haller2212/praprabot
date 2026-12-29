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
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.confirmation.ConfirmationOutcome;
import seraphim.dev.praprabot.confirmation.ConfirmationService;
import seraphim.dev.praprabot.confirmation.PairView;
import seraphim.dev.praprabot.confirmation.PairViewService;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.MessageService;
import seraphim.dev.praprabot.pair.ConfirmationStatus;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.preference.PreferenceService;
import seraphim.dev.praprabot.preference.PreferenceSummary;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.ParticipantView;
import seraphim.dev.praprabot.registration.RegistrationResult;
import seraphim.dev.praprabot.registration.RegistrationService;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TelegramUpdateHandlerTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Mock
    private UserService users;
    @Mock
    private RegistrationService registration;
    @Mock
    private PreferenceService preferences;
    @Mock
    private ConfirmationService confirmations;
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

    @BeforeEach
    void setUp() {
        GameProperties gameProperties = new GameProperties();
        gameProperties.setTimezone("UTC");
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        MessageService messages = new MessageService(source);

        handler = new TelegramUpdateHandler(users, registration, preferences, confirmations, events,
                pairViews, messages, adminCommands, api, processedUpdates, gameProperties,
                Clock.fixed(NOW, ZoneOffset.UTC));

        user = new User(100L, "alice", "Alice", null, NOW);
        ReflectionTestUtils.setField(user, "id", 1L);
    }

    @Test
    void newUserSeesOnlyRegistrationButton() {
        GameEvent event = event(10L, NOW.plus(Duration.ofDays(2)));
        when(users.findOrCreate(any())).thenReturn(user);
        when(events.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(registration.findParticipant(event, user)).thenReturn(Optional.empty());

        handler.handle(messageUpdate(10L, 500L, 100L, "/start"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).sendMessage(eq(500L), contains("Тайная дружба"), captor.capture());
        assertThat(callbacks(captor.getValue())).containsExactly("register");
        verify(processedUpdates).save(any(ProcessedUpdate.class));
    }

    @Test
    void ignoresAlreadyProcessedUpdate() {
        when(processedUpdates.existsByUpdateId(11L)).thenReturn(true);

        handler.handle(messageUpdate(11L, 500L, 100L, "/start"));

        verifyNoInteractions(users, api);
        verify(processedUpdates, never()).save(any());
    }

    @Test
    void showsEventDetailsBeforeRegistration() {
        GameEvent event = event(10L, NOW.plus(Duration.ofDays(2)));
        when(users.findOrCreate(any())).thenReturn(user);
        when(events.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(registration.findParticipant(event, user)).thenReturn(Optional.empty());

        handler.handle(callbackUpdate(12L, 500L, 100L, "register"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).sendMessage(eq(500L), contains("Начало:"), captor.capture());
        assertThat(callbacks(captor.getValue()))
                .containsExactly("register_confirm", "register_cancel");
        verify(registration, never()).register(any());
        verify(api).answerCallbackQuery("cb-12", null);
    }

    @Test
    void confirmsRegistrationFromDetails() {
        GameEvent event = event(10L, NOW.plus(Duration.ofDays(2)));
        EventParticipant participant = new EventParticipant(event, user, null, NOW);
        when(users.findOrCreate(any())).thenReturn(user);
        when(registration.register(user)).thenReturn(new RegistrationResult(event, participant, true));

        handler.handle(callbackUpdate(15L, 500L, 100L, "register_confirm"));

        verify(registration).register(user);
        verify(api).sendMessage(eq(500L), contains("записан"), isNull());
        verify(api).answerCallbackQuery("cb-15", null);
    }

    @Test
    void registeredUserSeesOnlyCancellation() {
        GameEvent event = event(10L, NOW.plus(Duration.ofDays(2)));
        EventParticipant participant = new EventParticipant(event, user, null, NOW);
        when(users.findOrCreate(any())).thenReturn(user);
        when(events.findRegistrationOpenEvent()).thenReturn(Optional.of(event));
        when(registration.findParticipant(event, user)).thenReturn(Optional.of(participant));

        handler.handle(messageUpdate(16L, 500L, 100L, "/menu"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).sendMessage(eq(500L), anyString(), captor.capture());
        assertThat(callbacks(captor.getValue())).containsExactly("cancel");
    }

    @Test
    void activeParticipantSeesPreferencesAndParticipants() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(1)));
        EventParticipant participant = new EventParticipant(event, user, null, NOW);
        when(users.findOrCreate(any())).thenReturn(user);
        when(events.findCurrentEvent()).thenReturn(Optional.of(event));
        when(registration.findParticipant(event, user)).thenReturn(Optional.of(participant));

        handler.handle(messageUpdate(17L, 500L, 100L, "/menu"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).sendMessage(eq(500L), anyString(), captor.capture());
        assertThat(callbacks(captor.getValue()))
                .containsExactly("prefs", "participants");
    }

    @Test
    void pairedParticipantSeesPairAndParticipants() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        EventParticipant participant = new EventParticipant(event, user, null, NOW);
        participant.markMatched(NOW);
        Pair pair = Pair.pending(10L, 1L, 2L, NOW);
        ReflectionTestUtils.setField(pair, "id", 100L);

        when(users.findOrCreate(any())).thenReturn(user);
        when(events.findCurrentEvent()).thenReturn(Optional.of(event));
        when(registration.findParticipant(event, user)).thenReturn(Optional.of(participant));
        when(pairViews.currentPair(10L, 1L))
                .thenReturn(Optional.of(new PairView(pair, "@bob", ConfirmationStatus.PENDING)));

        handler.handle(messageUpdate(18L, 500L, 100L, "/menu"));

        ArgumentCaptor<InlineKeyboardMarkup> captor = ArgumentCaptor.forClass(InlineKeyboardMarkup.class);
        verify(api).sendMessage(eq(500L), anyString(), captor.capture());
        assertThat(callbacks(captor.getValue()))
                .containsExactly("my_pair", "participants");
    }

    @Test
    void confirmsPairFromCallback() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(25)));
        Pair pair = Pair.pending(10L, 1L, 2L, NOW);
        ReflectionTestUtils.setField(pair, "id", 100L);
        when(users.findOrCreate(any())).thenReturn(user);
        when(confirmations.confirm(1L, 100L))
                .thenReturn(new ConfirmationOutcome(pair, event, true, List.of()));
        when(pairViews.currentPair(10L, 1L))
                .thenReturn(Optional.of(new PairView(pair, "@bob", ConfirmationStatus.ACCEPTED)));

        handler.handle(callbackUpdate(13L, 500L, 100L, "confirm:100"));

        verify(api).answerCallbackQuery("cb-13", null);
        verify(api).sendMessage(eq(500L), contains("подтверждена"), isNull());
    }

    @Test
    void togglesPositivePreferenceAndRendersKeyboard() {
        GameEvent event = event(10L, NOW.minus(Duration.ofHours(1)));
        EventParticipant participant = new EventParticipant(event, user, null, NOW);
        PreferenceSummary positive = new PreferenceSummary(event, Set.of(2L), Set.of());
        PreferenceSummary empty = new PreferenceSummary(event, Set.of(), Set.of());

        when(users.findOrCreate(any())).thenReturn(user);
        when(events.requireCurrentEvent()).thenReturn(event);
        when(registration.findParticipant(event, user)).thenReturn(Optional.of(participant));
        when(preferences.getPreferences(event, user)).thenReturn(positive, empty);
        when(preferences.listCandidates(event, user))
                .thenReturn(List.of(new ParticipantView(2L, "@bob", "bob")));
        when(preferences.replacePreferences(user, Set.of(), Set.of())).thenReturn(empty);

        handler.handle(callbackUpdate(14L, 500L, 100L, "prefs_pos:2"));

        verify(preferences).replacePreferences(user, Set.of(), Set.of());
        verify(api).editMessageText(eq(500L), eq(1L), anyString(), any(InlineKeyboardMarkup.class));
        verify(api).answerCallbackQuery("cb-14", null);
    }

    @Test
    void technicalFailureWhileFindingUserIsPropagatedAndNotMarkedProcessed() {
        doThrow(new IllegalStateException("database unavailable"))
                .when(users).findOrCreate(any());

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> handler.handle(messageUpdate(20L, 500L, 100L, "/start")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("database unavailable");

        verify(processedUpdates, never()).save(any());
    }

    @Test
    void technicalFailureWhileConfirmingPairIsPropagatedAndNotMarkedProcessed() {
        when(users.findOrCreate(any())).thenReturn(user);
        doThrow(new IllegalStateException("confirmation failed"))
                .when(confirmations).confirm(1L, 100L);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> handler.handle(callbackUpdate(21L, 500L, 100L, "confirm:100")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("confirmation failed");

        verify(processedUpdates, never()).save(any());
        verify(api, never()).answerCallbackQuery(eq("cb-21"), any());
    }

    @Test
    void domainFailureIsHandledAndUpdateIsMarkedProcessed() {
        doThrow(new NotRegisteredException()).when(users).findOrCreate(any());

        handler.handle(messageUpdate(22L, 500L, 100L, "/start"));

        verify(api).sendMessage(eq(500L), contains("не зарегистрирован"), isNull());
        verify(processedUpdates).save(any(ProcessedUpdate.class));
    }

    private static TelegramUpdate messageUpdate(long updateId, long chatId, long userId, String text) {
        return new TelegramUpdate(updateId,
                new TelegramMessage(1L, new TelegramChat(chatId, "private"), telegramUser(userId), text),
                null);
    }

    private static TelegramUpdate callbackUpdate(long updateId, long chatId, long userId, String data) {
        TelegramUser from = telegramUser(userId);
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

    private static List<String> callbacks(InlineKeyboardMarkup keyboard) {
        return keyboard.inlineKeyboard().stream()
                .flatMap(List::stream)
                .map(InlineKeyboardButton::callbackData)
                .toList();
    }
}
