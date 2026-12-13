package seraphim.dev.praprabot.telegram;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.admin.AdminCommandHandler;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.exception.PreferencesClosedException;
import seraphim.dev.praprabot.common.exception.RegistrationClosedException;
import seraphim.dev.praprabot.common.time.EventStage;
import seraphim.dev.praprabot.confirmation.ConfirmationOutcome;
import seraphim.dev.praprabot.confirmation.ConfirmationService;
import seraphim.dev.praprabot.confirmation.PairView;
import seraphim.dev.praprabot.confirmation.PairViewService;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.MessageService;
import seraphim.dev.praprabot.preference.PreferenceService;
import seraphim.dev.praprabot.preference.PreferenceSummary;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.ParticipantView;
import seraphim.dev.praprabot.registration.RegistrationResult;
import seraphim.dev.praprabot.registration.RegistrationService;
import seraphim.dev.praprabot.user.TelegramProfile;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserService;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Маршрутизация Telegram updates: команды, callback-кнопки и пользовательские
 * ответы. Бизнес-решения принимаются сервисами, здесь — только интерфейс.
 */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class TelegramUpdateHandler {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final UserService users;
    private final RegistrationService registration;
    private final PreferenceService preferences;
    private final ConfirmationService confirmations;
    private final EventService events;
    private final PairViewService pairViews;
    private final MessageService messages;
    private final AdminCommandHandler adminCommands;
    private final TelegramApi api;
    private final ProcessedUpdateRepository processedUpdates;
    private final GameProperties gameProperties;
    private final Clock clock;

    public void handle(TelegramUpdate update) {
        if (processedUpdates.existsByUpdateId(update.updateId())) {
            return;
        }
        Long chatId = extractChatId(update);
        try {
            if (update.message() != null) {
                onMessage(update.message());
            } else if (update.callbackQuery() != null) {
                onCallback(update.callbackQuery());
            }
        } catch (DomainException e) {
            log.info("Доменная ошибка update_id={}: {}", update.updateId(), e.getMessage());
            sendTextSafe(chatId, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Ошибка обработки update_id={}", update.updateId(), e);
            sendTextSafe(chatId, messages.get("bot.error"));
        }
        processedUpdates.save(new ProcessedUpdate(update.updateId(), clock.instant()));
    }

    private void onMessage(TelegramMessage message) {
        TelegramUser from = message.from();
        if (from == null || from.isBot()) {
            return;
        }
        User user = ensureUser(from);
        long chatId = message.chat().id();
        String text = message.text() == null ? "" : message.text().trim();

        if (adminCommands.handleCommand(user, chatId, text)) {
            return;
        }
        if (text.startsWith("/start")) {
            sendMainMenu(user, chatId, messages.get("bot.start"));
        } else if (text.startsWith("/help")) {
            sendTextWithMenu(user, chatId, messages.get("bot.help"));
        } else if (text.startsWith("/menu")) {
            sendMainMenu(user, chatId, messages.get("bot.menu"));
        } else {
            sendMainMenu(user, chatId, messages.get("bot.unknown"));
        }
    }

    private void onCallback(TelegramCallbackQuery callback) {
        TelegramUser from = callback.from();
        if (from == null || from.isBot()) {
            return;
        }
        User user = ensureUser(from);
        long chatId = callback.message() != null
                ? callback.message().chat().id()
                : from.id();
        Long messageId = callback.message() != null ? callback.message().messageId() : null;
        String data = callback.data() == null ? "" : callback.data();

        if (adminCommands.handleCallback(user, chatId, messageId, data)) {
            answerCallback(callback.id(), null);
            return;
        }
        try {
            routeCallback(user, chatId, messageId, data);
            answerCallback(callback.id(), null);
        } catch (DomainException e) {
            log.info("Доменная ошибка callback data={}: {}", data, e.getMessage());
            answerCallback(callback.id(), shorten(e.getMessage(), 190));
        } catch (RuntimeException e) {
            log.error("Ошибка обработки callback data={}", data, e);
            answerCallback(callback.id(), messages.get("bot.error"));
        }
    }

    private void routeCallback(User user, long chatId, Long messageId, String data) {
        if (data.equals("register")) {
            onRegisterDetails(user, chatId);
        } else if (data.equals("register_confirm")) {
            onRegisterConfirm(user, chatId);
        } else if (data.equals("register_cancel")) {
            sendMainMenu(user, chatId, messages.get("bot.menu"));
        } else if (data.equals("cancel")) {
            onCancelRegistration(user, chatId);
        } else if (data.equals("prefs")) {
            onPreferences(user, chatId, messageId);
        } else if (data.startsWith("prefs_pos:")) {
            onTogglePreference(user, chatId, messageId, parseId(data), true);
        } else if (data.startsWith("prefs_neg:")) {
            onTogglePreference(user, chatId, messageId, parseId(data), false);
        } else if (data.equals("my_pair")) {
            onMyPair(user, chatId, messageId);
        } else if (data.equals("participants")) {
            onParticipants(user, chatId);
        } else if (data.startsWith("confirm:")) {
            onConfirm(user, chatId, parseId(data));
        } else if (data.startsWith("decline:")) {
            onDecline(user, chatId, parseId(data));
        } else if (data.equals("menu")) {
            sendMainMenu(user, chatId, messages.get("bot.menu"));
        } else {
            sendMainMenu(user, chatId, messages.get("bot.unknown"));
        }
    }

    /**
     * Показывает данные события перед записью. Регистрация происходит только
     * после нажатия «Подтвердить запись».
     */
    private void onRegisterDetails(User user, long chatId) {
        GameEvent event = events.findRegistrationOpenEvent()
                .orElseThrow(RegistrationClosedException::new);
        EventParticipant existing = registration.findParticipant(event, user).orElse(null);
        if (existing != null && existing.getStatus() == ParticipantStatus.REGISTERED) {
            send(chatId, messages.get("bot.already_registered", format(event.getStartAt())),
                    mainKeyboard(user));
            return;
        }
        String text = messages.get("bot.register_details",
                format(event.getStartAt()), format(event.getEndAt()));
        send(chatId, text, registerConfirmKeyboard());
    }

    private void onRegisterConfirm(User user, long chatId) {
        RegistrationResult result = registration.register(user);
        String text = messages.get(result.changed() ? "bot.registered" : "bot.already_registered",
                format(result.event().getStartAt()));
        sendTextWithMenu(user, chatId, text);
    }

    private void onCancelRegistration(User user, long chatId) {
        RegistrationResult result = registration.cancel(user);
        sendTextWithMenu(user, chatId,
                messages.get(result.changed() ? "bot.cancelled" : "bot.not_registered"));
    }

    private void onPreferences(User user, long chatId, Long messageId) {
        GameEvent event = events.requireCurrentEvent();
        EventParticipant participant = registration.findParticipant(event, user)
                .orElseThrow(NotRegisteredException::new);
        if (!participant.isRegistered()) {
            throw new PreferencesClosedException();
        }

        PreferenceSummary summary = preferences.getPreferences(event, user);
        List<ParticipantView> candidates = preferences.listCandidates(event, user);
        String text = buildPreferencesText(summary, candidates);
        InlineKeyboardMarkup keyboard = buildPreferencesKeyboard(summary, candidates);
        reply(chatId, messageId, text, keyboard);
    }

    private void onTogglePreference(User user, long chatId, Long messageId, long targetUserId, boolean positive) {
        GameEvent event = events.requireCurrentEvent();
        PreferenceSummary current = preferences.getPreferences(event, user);

        Set<Long> positiveTargets = new HashSet<>(current.positiveTargets());
        Set<Long> negativeTargets = new HashSet<>(current.negativeTargets());
        if (positive) {
            if (!positiveTargets.remove(targetUserId)) {
                negativeTargets.remove(targetUserId);
                positiveTargets.add(targetUserId);
            }
        } else if (!negativeTargets.remove(targetUserId)) {
            positiveTargets.remove(targetUserId);
            negativeTargets.add(targetUserId);
        }

        preferences.replacePreferences(user, positiveTargets, negativeTargets);
        onPreferences(user, chatId, messageId);
    }

    private void onMyPair(User user, long chatId, Long messageId) {
        GameEvent event = events.requireCurrentEvent();
        Optional<PairView> pair = pairViews.currentPair(event.getId(), user.getId());
        if (pair.isEmpty()) {
            sendTextWithMenu(user, chatId, messages.get("bot.pair_none"));
            return;
        }
        PairView view = pair.get();
        if (view.confirmed()) {
            sendTextWithMenu(user, chatId, messages.get("bot.pair_confirmed", view.partnerName()));
        } else if (view.myStatus() == seraphim.dev.praprabot.pair.ConfirmationStatus.ACCEPTED) {
            sendTextWithMenu(user, chatId, messages.get("bot.pair_waiting"));
        } else {
            reply(chatId, messageId, messages.get("bot.pair_pending", view.partnerName()),
                    confirmationKeyboard(view.pair().getId()));
        }
    }

    private void onConfirm(User user, long chatId, long pairId) {
        ConfirmationOutcome outcome = confirmations.confirm(user.getId(), pairId);
        if (outcome.confirmed()) {
            String partner = pairViews.currentPair(outcome.event().getId(), user.getId())
                    .map(PairView::partnerName)
                    .orElse("партнёр");
            sendTextWithMenu(user, chatId, messages.get("bot.pair_confirmed", partner));
        } else {
            sendTextWithMenu(user, chatId, messages.get("bot.pair_waiting"));
        }
    }

    private void onDecline(User user, long chatId, long pairId) {
        confirmations.decline(user.getId(), pairId);
        sendTextWithMenu(user, chatId, messages.get("bot.pair_declined"));
    }

    private void onParticipants(User user, long chatId) {
        GameEvent event = events.requireCurrentEvent();
        List<ParticipantView> participants = registration.listParticipants(event);
        if (participants.isEmpty()) {
            sendTextWithMenu(user, chatId, messages.get("bot.participants_empty"));
            return;
        }
        String list = IntStream.range(0, participants.size())
                .mapToObj(index -> messages.get("bot.list_item", index + 1, participants.get(index).displayName()))
                .collect(Collectors.joining("\n"));
        sendTextWithMenu(user, chatId, messages.get("bot.participants_header") + "\n\n" + list);
    }

    private String buildPreferencesText(PreferenceSummary summary, List<ParticipantView> candidates) {
        Map<Long, String> names = candidates.stream()
                .collect(Collectors.toMap(ParticipantView::userId, ParticipantView::displayName, (a, b) -> a));
        String positive = summary.positiveTargets().stream()
                .map(id -> names.getOrDefault(id, "участник"))
                .collect(Collectors.joining(", "));
        String negative = summary.negativeTargets().stream()
                .map(id -> names.getOrDefault(id, "участник"))
                .collect(Collectors.joining(", "));
        return messages.get("bot.prefs_header") + "\n\n"
                + messages.get("bot.prefs_positive",
                positive.isEmpty() ? messages.get("bot.prefs_empty") : positive) + "\n"
                + messages.get("bot.prefs_negative",
                negative.isEmpty() ? messages.get("bot.prefs_empty") : negative) + "\n\n"
                + messages.get("bot.prefs_hint",
                gameProperties.getMaxPositivePreferences(), gameProperties.getMaxNegativePreferences());
    }

    private InlineKeyboardMarkup buildPreferencesKeyboard(PreferenceSummary summary,
                                                          List<ParticipantView> candidates) {
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        for (ParticipantView candidate : candidates) {
            boolean positive = summary.positiveTargets().contains(candidate.userId());
            boolean negative = summary.negativeTargets().contains(candidate.userId());
            rows.add(List.of(
                    new InlineKeyboardButton(
                            buttonLabel(positive ? "✅" : "➕", candidate.displayName()),
                            "prefs_pos:" + candidate.userId()),
                    new InlineKeyboardButton(
                            buttonLabel(negative ? "🚫" : "➖", candidate.displayName()),
                            "prefs_neg:" + candidate.userId())));
        }
        rows.add(List.of(new InlineKeyboardButton(messages.get("button.back"), "menu")));
        return InlineKeyboardMarkup.of(rows);
    }

    /**
     * Кнопки только для действий, доступных пользователю прямо сейчас.
     * Новый участник видит только запись; записанный — отмену; участник
     * события — предпочтения/пару/список; и т.д.
     */
    private InlineKeyboardMarkup mainKeyboard(User user) {
        Instant now = clock.instant();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        events.findRegistrationOpenEvent().ifPresent(event -> {
            EventParticipant participant = registration.findParticipant(event, user).orElse(null);
            if (participant != null && participant.getStatus() == ParticipantStatus.REGISTERED) {
                rows.add(row(button("button.cancel", "cancel")));
            } else {
                rows.add(row(button("button.register", "register")));
            }
        });

        events.findCurrentEvent().ifPresent(event -> {
            EventParticipant participant = registration.findParticipant(event, user).orElse(null);
            if (participant == null) {
                return;
            }
            boolean active = participant.getStatus() == ParticipantStatus.REGISTERED
                    || participant.getStatus() == ParticipantStatus.MATCHED
                    || participant.getStatus() == ParticipantStatus.CONFIRMED;
            if (!active) {
                return;
            }
            if (event.stageAt(now) == EventStage.PREFERENCES
                    && participant.getStatus() == ParticipantStatus.REGISTERED) {
                rows.add(row(button("button.preferences", "prefs")));
            }
            if (pairViews.currentPair(event.getId(), user.getId()).isPresent()) {
                rows.add(row(button("button.my_pair", "my_pair")));
            }
            rows.add(row(button("button.participants", "participants")));
        });

        return rows.isEmpty() ? null : InlineKeyboardMarkup.of(rows);
    }

    private InlineKeyboardButton button(String labelKey, String callbackData) {
        return new InlineKeyboardButton(messages.get(labelKey), callbackData);
    }

    private static List<InlineKeyboardButton> row(InlineKeyboardButton... buttons) {
        return List.of(buttons);
    }

    private InlineKeyboardMarkup registerConfirmKeyboard() {
        return InlineKeyboardMarkup.of(List.of(List.of(
                button("button.register_confirm", "register_confirm"),
                button("button.register_cancel", "register_cancel"))));
    }

    private InlineKeyboardMarkup confirmationKeyboard(long pairId) {
        return InlineKeyboardMarkup.of(List.of(List.of(
                new InlineKeyboardButton(messages.get("button.confirm"), "confirm:" + pairId),
                new InlineKeyboardButton(messages.get("button.decline"), "decline:" + pairId))));
    }

    private String format(Instant instant) {
        return DATE_FORMAT.format(instant.atZone(gameProperties.zoneId()));
    }

    private void sendMainMenu(User user, long chatId, String text) {
        InlineKeyboardMarkup keyboard = mainKeyboard(user);
        String fullText = keyboard == null
                ? text + "\n\n" + messages.get("bot.no_actions")
                : text;
        send(chatId, fullText, keyboard);
    }

    private void sendTextWithMenu(User user, long chatId, String text) {
        send(chatId, text, mainKeyboard(user));
    }

    private void sendText(long chatId, String text) {
        send(chatId, text, null);
    }

    private void send(long chatId, String text, InlineKeyboardMarkup keyboard) {
        try {
            api.sendMessage(chatId, text, keyboard);
        } catch (RuntimeException e) {
            log.warn("Не удалось отправить сообщение chatId={}: {}", chatId, e.getMessage());
        }
    }

    private void sendTextSafe(Long chatId, String text) {
        if (chatId != null) {
            sendText(chatId, text);
        }
    }

    private void reply(long chatId, Long messageId, String text, InlineKeyboardMarkup keyboard) {
        if (messageId != null) {
            try {
                api.editMessageText(chatId, messageId, text, keyboard);
                return;
            } catch (RuntimeException e) {
                log.debug("editMessageText не удался: {}", e.getMessage());
            }
        }
        send(chatId, text, keyboard);
    }

    private void answerCallback(String callbackQueryId, String text) {
        try {
            api.answerCallbackQuery(callbackQueryId, text);
        } catch (RuntimeException e) {
            log.debug("answerCallbackQuery не удался: {}", e.getMessage());
        }
    }

    private User ensureUser(TelegramUser from) {
        return users.findOrCreate(new TelegramProfile(
                from.id(), from.username(), from.firstName(), from.lastName()));
    }

    private static Long extractChatId(TelegramUpdate update) {
        if (update.message() != null) {
            return update.message().chat().id();
        }
        TelegramCallbackQuery callback = update.callbackQuery();
        if (callback == null) {
            return null;
        }
        return callback.message() != null ? callback.message().chat().id() : callback.from().id();
    }

    private static long parseId(String data) {
        return Long.parseLong(data.substring(data.indexOf(':') + 1));
    }

    private static String buttonLabel(String prefix, String name) {
        String label = prefix + " " + name;
        return label.length() <= 60 ? label : label.substring(0, 57) + "…";
    }

    private static String shorten(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength - 1) + "…";
    }
}
