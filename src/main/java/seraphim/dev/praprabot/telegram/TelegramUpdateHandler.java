package seraphim.dev.praprabot.telegram;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.admin.AdminCommandHandler;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.common.exception.EventNotActiveException;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.exception.ParticipantAccessDeniedException;
import seraphim.dev.praprabot.common.exception.PreferencesClosedException;
import seraphim.dev.praprabot.common.exception.RegistrationClosedException;
import seraphim.dev.praprabot.confirmation.ConfirmationOutcome;
import seraphim.dev.praprabot.confirmation.ConfirmationService;
import seraphim.dev.praprabot.confirmation.PairView;
import seraphim.dev.praprabot.confirmation.PairViewService;
import seraphim.dev.praprabot.confirmation.WithdrawalService;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.MessageService;
import seraphim.dev.praprabot.participant.DeletionOutcome;
import seraphim.dev.praprabot.participant.DeletionService;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantService;
import seraphim.dev.praprabot.participant.ParticipantWizard;
import seraphim.dev.praprabot.preference.PreferenceService;
import seraphim.dev.praprabot.preference.PreferenceSummary;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.ParticipantView;
import seraphim.dev.praprabot.registration.RegistrationResult;
import seraphim.dev.praprabot.registration.RegistrationService;
import seraphim.dev.praprabot.report.ReportFlow;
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
 * Маршрутизация Telegram updates. Пользовательская единица работы — реальный
 * участник, которым управляет Telegram-аккаунт (сам участник или представитель).
 */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class TelegramUpdateHandler {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final UserService users;
    private final ParticipantService participantService;
    private final ParticipantWizard wizard;
    private final ReportFlow reportFlow;
    private final RegistrationService registration;
    private final PreferenceService preferences;
    private final ConfirmationService confirmations;
    private final WithdrawalService withdrawalService;
    private final DeletionService deletionService;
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

        if (text.startsWith("/")) {
            wizard.cancel(user);
            if (adminCommands.handleCommand(user, chatId, text)) {
                return;
            }
            if (text.startsWith("/start")) {
                sendMainMenu(user, chatId, messages.get("bot.start"));
            } else if (text.startsWith("/help")) {
                sendMainMenu(user, chatId, messages.get("bot.help"));
            } else if (text.startsWith("/menu")) {
                sendMainMenu(user, chatId, messages.get("bot.menu"));
            } else {
                sendMainMenu(user, chatId, messages.get("bot.unknown"));
            }
            return;
        }

        if (reportFlow.isActive(user)) {
            reportFlow.handleText(user, chatId, text);
            return;
        }

        if (wizard.isActive(user)) {
            Optional<Long> completed = wizard.handleText(user, chatId, text);
            if (completed.isPresent()) {
                afterWizard(user, chatId, completed.get());
            }
            return;
        }
        sendMainMenu(user, chatId, messages.get("bot.unknown"));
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
            if (reportFlow.handleCallback(user, chatId, data)) {
                answerCallback(callback.id(), null);
                return;
            }
            if (data.startsWith("wizard_")) {
                if (data.equals("wizard_cancel")) {
                    wizard.cancel(user);
                    answerCallback(callback.id(), null);
                    sendMainMenu(user, chatId, messages.get("bot.menu"));
                    return;
                }
                Optional<Long> completed = wizard.handleCallback(user, chatId, data);
                answerCallback(callback.id(), null);
                completed.ifPresent(participantId -> afterWizard(user, chatId, participantId));
                return;
            }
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
        if (data.equals("participant_add")) {
            wizard.startAdd(user, chatId);
            return;
        }
        if (data.equals("participants_list")) {
            showParticipantsList(user, chatId, messageId);
            return;
        }
        if (data.equals("menu")) {
            sendMainMenu(user, chatId, messages.get("bot.menu"));
            return;
        }
        if (data.startsWith("p_")) {
            routeParticipantCallback(user, chatId, messageId, data);
            return;
        }
        routeLegacyCallback(user, chatId, messageId, data);
    }

    private void routeParticipantCallback(User user, long chatId, Long messageId, String data) {
        String[] parts = data.split(":");
        if (data.startsWith("p_menu:")) {
            showParticipantMenu(user, chatId, messageId, parseId(parts, 1));
        } else if (data.startsWith("p_register:")) {
            onParticipantRegisterDetails(user, chatId, parseId(parts, 1));
        } else if (data.startsWith("p_register_confirm:")) {
            onParticipantRegisterConfirm(user, chatId, parseId(parts, 1));
        } else if (data.startsWith("p_cancel:")) {
            onParticipantCancel(user, chatId, parseId(parts, 1));
        } else if (data.startsWith("p_prefs:")) {
            onPreferences(user, chatId, messageId, parseId(parts, 1));
        } else if (data.startsWith("p_prefs_want:")) {
            onSetPreference(user, chatId, messageId, parseId(parts, 1), parseId(parts, 2), "WANT");
        } else if (data.startsWith("p_prefs_neutral:")) {
            onSetPreference(user, chatId, messageId, parseId(parts, 1), parseId(parts, 2), "NEUTRAL");
        } else if (data.startsWith("p_prefs_avoid:")) {
            onSetPreference(user, chatId, messageId, parseId(parts, 1), parseId(parts, 2), "AVOID");
        } else if (data.startsWith("p_prefs_clear:")) {
            onClearPreferences(user, chatId, messageId, parseId(parts, 1));
        } else if (data.startsWith("p_withdraw:")) {
            onWithdrawRequest(user, chatId, messageId, parseId(parts, 1));
        } else if (data.startsWith("p_withdraw_confirm:")) {
            onWithdrawConfirm(user, chatId, parseId(parts, 1));
        } else if (data.startsWith("p_delete:")) {
            onDeleteRequest(user, chatId, messageId, parseId(parts, 1));
        } else if (data.startsWith("p_delete_confirm:")) {
            onDeleteConfirm(user, chatId, parseId(parts, 1));
        } else if (data.startsWith("p_prefs_pos:")) {
            onTogglePreference(user, chatId, messageId, parseId(parts, 1), parseId(parts, 2), true);
        } else if (data.startsWith("p_prefs_neg:")) {
            onTogglePreference(user, chatId, messageId, parseId(parts, 1), parseId(parts, 2), false);
        } else if (data.startsWith("p_my_pair:")) {
            onMyPair(user, chatId, messageId, parseId(parts, 1));
        } else if (data.startsWith("p_participants:")) {
            onParticipants(user, chatId, parseId(parts, 1));
        } else if (data.startsWith("confirm:")) {
            onConfirm(user, chatId, parseId(parts, 1), parseId(parts, 2));
        } else if (data.startsWith("decline:")) {
            onDecline(user, chatId, parseId(parts, 1), parseId(parts, 2));
        } else {
            sendMainMenu(user, chatId, messages.get("bot.unknown"));
        }
    }

    /**
     * Совместимость со старыми кнопками: действия применяются к единственному
     * участнику, если он у аккаунта один.
     */
    private void routeLegacyCallback(User user, long chatId, Long messageId, String data) {
        List<Participant> owned = participantService.listOwned(user);
        if (data.equals("register")) {
            if (owned.isEmpty()) {
                wizard.startAdd(user, chatId);
            } else if (owned.size() == 1) {
                onParticipantRegisterDetails(user, chatId, owned.getFirst().getId());
            } else {
                showParticipantsList(user, chatId, messageId);
            }
            return;
        }
        if (owned.size() != 1) {
            if (data.equals("register_confirm") || data.equals("register_cancel")) {
                sendMainMenu(user, chatId, messages.get("bot.menu"));
            } else {
                showParticipantsList(user, chatId, messageId);
            }
            return;
        }
        long participantId = owned.getFirst().getId();
        if (data.equals("register_confirm")) {
            onParticipantRegisterConfirm(user, chatId, participantId);
        } else if (data.equals("register_cancel") || data.equals("menu")) {
            sendMainMenu(user, chatId, messages.get("bot.menu"));
        } else if (data.equals("cancel")) {
            onParticipantCancel(user, chatId, participantId);
        } else if (data.equals("prefs")) {
            onPreferences(user, chatId, messageId, participantId);
        } else if (data.startsWith("prefs_pos:")) {
            onTogglePreference(user, chatId, messageId, participantId, parseId(data), true);
        } else if (data.startsWith("prefs_neg:")) {
            onTogglePreference(user, chatId, messageId, participantId, parseId(data), false);
        } else if (data.equals("my_pair")) {
            onMyPair(user, chatId, messageId, participantId);
        } else if (data.equals("participants")) {
            onParticipants(user, chatId, participantId);
        } else {
            sendMainMenu(user, chatId, messages.get("bot.unknown"));
        }
    }

    private void afterWizard(User user, long chatId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        if (events.findRegistrationOpenEvent().isPresent()) {
            onParticipantRegisterDetails(user, chatId, participant.getId());
        } else {
            showParticipantMenu(user, chatId, null, participant.getId());
        }
    }

    private void sendMainMenu(User user, long chatId, String text) {
        List<Participant> owned = participantService.listOwned(user);
        InlineKeyboardMarkup keyboard;
        if (owned.isEmpty()) {
            keyboard = InlineKeyboardMarkup.of(List.of(
                    row(button("button.register", "participant_add")),
                    row(button("button.report", "report_start"))));
        } else {
            keyboard = InlineKeyboardMarkup.of(List.of(
                    row(button("button.my_participants", "participants_list")),
                    row(button("button.add_participant", "participant_add")),
                    row(button("button.report", "report_start"))));
        }
        send(chatId, text, keyboard);
    }

    private void showParticipantsList(User user, long chatId, Long messageId) {
        List<Participant> owned = participantService.listOwned(user);
        if (owned.isEmpty()) {
            sendMainMenu(user, chatId, messages.get("bot.menu"));
            return;
        }
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        for (Participant participant : owned) {
            rows.add(row(button(participant.shortName(), "p_menu:" + participant.getId())));
        }
        rows.add(row(button("button.add_participant", "participant_add")));
        rows.add(row(button("button.back", "menu")));
        reply(chatId, messageId, messages.get("bot.participants_list_header"),
                InlineKeyboardMarkup.of(rows));
    }

    private void showParticipantMenu(User user, long chatId, Long messageId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        String text = messages.get("bot.participant_menu",
                participant.fullName(), participant.getRegion().getName());
        reply(chatId, messageId, text, participantKeyboard(participant));
    }

    private InlineKeyboardMarkup participantKeyboard(Participant participant) {
        Instant now = clock.instant();
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();

        Optional<GameEvent> registrationEvent = events.findRegistrationOpenEvent();
        if (registrationEvent.isPresent()) {
            boolean registered = registration.findParticipant(registrationEvent.get(), participant)
                    .map(registration -> registration.getStatus() != ParticipantStatus.CANCELLED)
                    .orElse(false);
            rows.add(row(registered
                    ? button("button.cancel", "p_cancel:" + participant.getId())
                    : button("button.register", "p_register:" + participant.getId())));
        }

        events.findPreferencesEvent().ifPresent(preferencesEvent -> {
            Optional<EventParticipant> preferencesRegistration =
                    registration.findParticipant(preferencesEvent, participant);
            if (preferencesRegistration.isPresent()) {
                ParticipantStatus preferencesStatus = preferencesRegistration.get().getStatus();
                if (preferencesStatus == ParticipantStatus.REGISTERED) {
                    rows.add(row(button("button.preferences", "p_prefs:" + participant.getId())));
                }
                if (preferencesStatus == ParticipantStatus.REGISTERED
                        || preferencesStatus == ParticipantStatus.MATCHED) {
                    rows.add(row(button("button.withdraw", "p_withdraw:" + participant.getId())));
                }
            }
        });

        Optional<GameEvent> currentEvent = events.findCurrentEvent();
        if (currentEvent.isPresent()) {
            GameEvent event = currentEvent.get();
            Optional<EventParticipant> current = registration.findParticipant(event, participant);
            if (current.isPresent()) {
                ParticipantStatus status = current.get().getStatus();
                boolean active = status == ParticipantStatus.REGISTERED
                        || status == ParticipantStatus.MATCHED
                        || status == ParticipantStatus.CONFIRMED;
                if (active) {
                    if (pairViews.currentPair(event.getId(), participant.getId()).isPresent()) {
                        rows.add(row(button("button.my_pair", "p_my_pair:" + participant.getId())));
                    }
                    rows.add(row(button("button.participants", "p_participants:" + participant.getId())));
                }
            }
        }

        rows.add(row(button("button.delete_data", "p_delete:" + participant.getId())));
        rows.add(row(button("button.to_participants", "participants_list")));
        return InlineKeyboardMarkup.of(rows);
    }

    private void onParticipantRegisterDetails(User user, long chatId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        GameEvent event = events.findRegistrationOpenEvent()
                .orElseThrow(RegistrationClosedException::new);
        boolean registered = registration.findParticipant(event, participant)
                .map(registration -> registration.getStatus() != ParticipantStatus.CANCELLED)
                .orElse(false);
        if (registered) {
            send(chatId, messages.get("bot.already_registered", format(event.getStartAt())),
                    participantKeyboard(participant));
            return;
        }
        String text = messages.get("bot.register_details",
                format(event.getStartAt()), format(event.getEndAt()));
        InlineKeyboardMarkup keyboard = InlineKeyboardMarkup.of(List.of(
                row(button("button.register_confirm", "p_register_confirm:" + participantId),
                        button("button.register_cancel", "p_menu:" + participantId))));
        send(chatId, text, keyboard);
    }

    private void onParticipantRegisterConfirm(User user, long chatId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        RegistrationResult result = registration.register(participant);
        String text = messages.get(result.changed() ? "bot.registered" : "bot.already_registered",
                format(result.event().getStartAt()));
        sendTextWithParticipantMenu(chatId, text, participant);
    }

    private void onParticipantCancel(User user, long chatId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        RegistrationResult result = registration.cancel(participant);
        String text = messages.get(result.changed() ? "bot.cancelled" : "bot.not_registered");
        sendTextWithParticipantMenu(chatId, text, participant);
    }

    private void onPreferences(User user, long chatId, Long messageId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        GameEvent event = events.findPreferencesEvent().orElseThrow(EventNotActiveException::new);
        EventParticipant registrationEntry = registration.findParticipant(event, participant)
                .orElseThrow(NotRegisteredException::new);
        if (!registrationEntry.isRegistered()) {
            throw new PreferencesClosedException();
        }

        PreferenceSummary summary = preferences.getPreferences(event, participant);
        List<ParticipantView> candidates = preferences.listCandidates(event, participant);
        String text = buildPreferencesText(summary, candidates);
        InlineKeyboardMarkup keyboard = buildPreferencesKeyboard(summary, candidates, participantId);
        reply(chatId, messageId, text, keyboard);
    }

    private void onTogglePreference(User user, long chatId, Long messageId,
                                    long participantId, long targetParticipantId, boolean positive) {
        Participant participant = requireOwned(user, participantId);
        GameEvent event = events.findPreferencesEvent().orElseThrow(EventNotActiveException::new);
        PreferenceSummary current = preferences.getPreferences(event, participant);

        Set<Long> positiveTargets = new HashSet<>(current.positiveTargets());
        Set<Long> negativeTargets = new HashSet<>(current.negativeTargets());
        if (positive) {
            if (!positiveTargets.remove(targetParticipantId)) {
                negativeTargets.remove(targetParticipantId);
                positiveTargets.add(targetParticipantId);
            }
        } else if (!negativeTargets.remove(targetParticipantId)) {
            positiveTargets.remove(targetParticipantId);
            negativeTargets.add(targetParticipantId);
        }

        preferences.replacePreferences(participant, positiveTargets, negativeTargets);
        onPreferences(user, chatId, messageId, participantId);
    }

    private void onSetPreference(User user, long chatId, Long messageId,
                                 long participantId, long targetParticipantId, String mode) {
        Participant participant = requireOwned(user, participantId);
        GameEvent event = events.findPreferencesEvent().orElseThrow(EventNotActiveException::new);
        PreferenceSummary current = preferences.getPreferences(event, participant);

        Set<Long> positiveTargets = new HashSet<>(current.positiveTargets());
        Set<Long> negativeTargets = new HashSet<>(current.negativeTargets());
        positiveTargets.remove(targetParticipantId);
        negativeTargets.remove(targetParticipantId);
        if ("WANT".equals(mode)) {
            positiveTargets.add(targetParticipantId);
        } else if ("AVOID".equals(mode)) {
            negativeTargets.add(targetParticipantId);
        }

        preferences.replacePreferences(participant, positiveTargets, negativeTargets);
        onPreferences(user, chatId, messageId, participantId);
    }

    private void onClearPreferences(User user, long chatId, Long messageId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        GameEvent event = events.findPreferencesEvent().orElseThrow(EventNotActiveException::new);
        preferences.replacePreferences(participant, Set.of(), Set.of());
        onPreferences(user, chatId, messageId, participantId);
    }

    private void onWithdrawRequest(User user, long chatId, Long messageId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        String text = messages.get("bot.withdraw_confirm", participant.fullName());
        InlineKeyboardMarkup keyboard = InlineKeyboardMarkup.of(List.of(
                row(button("button.withdraw_confirm", "p_withdraw_confirm:" + participantId)),
                row(button("button.withdraw_cancel", "p_menu:" + participantId))));
        reply(chatId, messageId, text, keyboard);
    }

    private void onWithdrawConfirm(User user, long chatId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        withdrawalService.withdraw(participant);
        sendTextWithParticipantMenu(chatId, messages.get("bot.withdrawn", participant.fullName()), participant);
    }

    private void onDeleteRequest(User user, long chatId, Long messageId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        InlineKeyboardMarkup keyboard = InlineKeyboardMarkup.of(List.of(
                row(button("button.delete_confirm", "p_delete_confirm:" + participantId)),
                row(button("button.delete_cancel", "p_menu:" + participantId))));
        reply(chatId, messageId, messages.get("bot.delete_confirm", participant.fullName()), keyboard);
    }

    private void onDeleteConfirm(User user, long chatId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        DeletionOutcome outcome = deletionService.requestSelfDeletion(participant, user);
        if (outcome.deferred()) {
            sendTextWithParticipantMenu(chatId,
                    messages.get("bot.delete_deferred", participant.fullName(), format(outcome.dueAt())),
                    participant);
        } else {
            sendMainMenu(user, chatId, messages.get("bot.delete_done"));
        }
    }

    private void onMyPair(User user, long chatId, Long messageId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        GameEvent event = events.requireCurrentEvent();
        Optional<PairView> pair = pairViews.currentPair(event.getId(), participantId);
        if (pair.isEmpty()) {
            sendTextWithParticipantMenu(chatId, messages.get("bot.pair_none"), participant);
            return;
        }
        PairView view = pair.get();
        if (view.confirmed()) {
            sendTextWithParticipantMenu(chatId,
                    messages.get("bot.pair_confirmed", view.partnerName()), participant);
        } else if (view.myStatus() == seraphim.dev.praprabot.pair.ConfirmationStatus.ACCEPTED) {
            sendTextWithParticipantMenu(chatId, messages.get("bot.pair_waiting"), participant);
        } else {
            InlineKeyboardMarkup keyboard = InlineKeyboardMarkup.of(List.of(
                    row(button("button.confirm", "confirm:" + view.pair().getId() + ":" + participantId),
                            button("button.decline", "decline:" + view.pair().getId() + ":" + participantId)),
                    row(button("button.to_participants", "participants_list"))));
            reply(chatId, messageId, messages.get("bot.pair_pending", view.partnerName()), keyboard);
        }
    }

    private void onConfirm(User user, long chatId, long pairId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        ConfirmationOutcome outcome = confirmations.confirm(participantId, pairId);
        if (outcome.confirmed()) {
            String partner = pairViews.currentPair(outcome.event().getId(), participantId)
                    .map(PairView::partnerName)
                    .orElse("партнёр");
            sendTextWithParticipantMenu(chatId,
                    messages.get("bot.pair_confirmed", partner), participant);
        } else {
            sendTextWithParticipantMenu(chatId, messages.get("bot.pair_waiting"), participant);
        }
    }

    private void onDecline(User user, long chatId, long pairId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        confirmations.decline(participantId, pairId);
        sendTextWithParticipantMenu(chatId, messages.get("bot.pair_declined"), participant);
    }

    private void onParticipants(User user, long chatId, long participantId) {
        Participant participant = requireOwned(user, participantId);
        GameEvent event = events.requireCurrentEvent();
        List<ParticipantView> list = registration.listParticipants(event);
        String text;
        if (list.isEmpty()) {
            text = messages.get("bot.participants_empty");
        } else {
            String lines = IntStream.range(0, list.size())
                    .mapToObj(index -> messages.get("bot.list_item", index + 1, list.get(index).displayName()))
                    .collect(Collectors.joining("\n"));
            text = messages.get("bot.participants_header") + "\n\n" + lines;
        }
        sendTextWithParticipantMenu(chatId, text, participant);
    }

    private String buildPreferencesText(PreferenceSummary summary, List<ParticipantView> candidates) {
        Map<Long, String> names = candidates.stream()
                .collect(Collectors.toMap(ParticipantView::participantId, ParticipantView::displayName, (a, b) -> a));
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
                                                          List<ParticipantView> candidates,
                                                          long participantId) {
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        for (ParticipantView candidate : candidates) {
            boolean positive = summary.positiveTargets().contains(candidate.participantId());
            boolean negative = summary.negativeTargets().contains(candidate.participantId());
            boolean neutral = !positive && !negative;
            rows.add(row(
                    new InlineKeyboardButton(
                            (positive ? "✅ " : "") + candidate.displayName() + " — "
                                    + messages.get("button.prefs_want"),
                            "p_prefs_want:" + participantId + ":" + candidate.participantId()),
                    new InlineKeyboardButton(
                            (neutral ? "• " : "") + messages.get("button.prefs_neutral"),
                            "p_prefs_neutral:" + participantId + ":" + candidate.participantId()),
                    new InlineKeyboardButton(
                            (negative ? "⛔ " : "") + messages.get("button.prefs_avoid"),
                            "p_prefs_avoid:" + participantId + ":" + candidate.participantId())));
        }
        rows.add(row(button("button.prefs_clear", "p_prefs_clear:" + participantId)));
        rows.add(row(button("button.to_participants", "participants_list")));
        return InlineKeyboardMarkup.of(rows);
    }

    private void sendTextWithParticipantMenu(long chatId, String text, Participant participant) {
        send(chatId, text, participantKeyboard(participant));
    }

    private Participant requireOwned(User user, long participantId) {
        return participantService.findOwned(user, participantId)
                .orElseThrow(ParticipantAccessDeniedException::new);
    }

    private InlineKeyboardButton button(String labelKey, String callbackData) {
        return new InlineKeyboardButton(messages.get(labelKey), callbackData);
    }

    private static List<InlineKeyboardButton> row(InlineKeyboardButton... buttons) {
        return List.of(buttons);
    }

    private InlineKeyboardMarkup keyboard(InlineKeyboardButton... buttons) {
        return InlineKeyboardMarkup.of(List.of(row(buttons)));
    }

    private String format(Instant instant) {
        return DATE_FORMAT.format(instant.atZone(gameProperties.zoneId()));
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
            send(chatId, text, null);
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
        return parseId(data.split(":"), 1);
    }

    private static long parseId(String[] parts, int index) {
        return Long.parseLong(parts[index]);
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
