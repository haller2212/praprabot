package seraphim.dev.praprabot.report;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.notification.MessageService;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantService;
import seraphim.dev.praprabot.telegram.BotSession;
import seraphim.dev.praprabot.telegram.BotSessionRepository;
import seraphim.dev.praprabot.telegram.InlineKeyboardButton;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.telegram.TelegramApi;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * Диалог обращения к администратору: отзыв, вопрос, жалоба, техническая
 * проблема. Текст сохраняется как Report и попадает в админ-панель.
 */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class ReportFlow {

    private static final String CONTEXT = "REPORT";
    private static final String STEP_TYPE = "TYPE";
    private static final String STEP_TEXT = "TEXT";

    private final BotSessionRepository sessions;
    private final TelegramApi api;
    private final MessageService messages;
    private final ReportService reports;
    private final ParticipantService participants;
    private final Clock clock;

    public boolean isActive(User user) {
        return sessions.findById(user.getId())
                .map(session -> CONTEXT.equals(session.getContext()))
                .orElse(false);
    }

    public boolean handleCallback(User user, long chatId, String data) {
        if (data.equals("review_start")) {
            startText(user, chatId, ReportType.REVIEW);
            return true;
        }
        if (data.equals("report_start")) {
            startTypeSelection(user, chatId);
            return true;
        }
        if (data.equals("report_cancel")) {
            sessions.deleteByUserId(user.getId());
            send(chatId, messages.get("report.cancelled"), null);
            return true;
        }
        if (data.startsWith("report_type:")) {
            if (!isStep(user, STEP_TYPE)) {
                return false;
            }
            ReportType type;
            try {
                type = ReportType.valueOf(data.substring("report_type:".length()));
            } catch (IllegalArgumentException e) {
                return true;
            }
            startText(user, chatId, type);
            return true;
        }
        return false;
    }

    public void handleText(User user, long chatId, String text) {
        Optional<BotSession> session = sessions.findById(user.getId())
                .filter(current -> CONTEXT.equals(current.getContext()));
        if (session.isEmpty()) {
            return;
        }
        if (!STEP_TEXT.equals(session.get().getStep())) {
            startTypeSelection(user, chatId);
            return;
        }
        ReportType type;
        try {
            type = ReportType.valueOf(session.get().getPayload());
        } catch (RuntimeException e) {
            startTypeSelection(user, chatId);
            return;
        }
        String value = text == null ? "" : text.trim();
        if (value.isEmpty() || value.length() > 4000) {
            send(chatId, messages.get("report.invalid"), cancelKeyboard());
            return;
        }
        List<Participant> owned = participants.listOwned(user);
        Long participantId = owned.size() == 1 ? owned.getFirst().getId() : null;
        Report saved = reports.submit(user, participantId, type, value);
        sessions.deleteByUserId(user.getId());
        String done = type == ReportType.REVIEW
                ? messages.get("report.thanks_review")
                : messages.get("report.saved", saved.getId());
        send(chatId, done, null);
    }

    private void startTypeSelection(User user, long chatId) {
        save(user, STEP_TYPE, "");
        send(chatId, messages.get("report.menu"), InlineKeyboardMarkup.of(List.of(
                List.of(new InlineKeyboardButton(messages.get("report.type.review"), "report_type:REVIEW"),
                        new InlineKeyboardButton(messages.get("report.type.question"), "report_type:QUESTION")),
                List.of(new InlineKeyboardButton(messages.get("report.type.complaint"), "report_type:COMPLAINT"),
                        new InlineKeyboardButton(messages.get("report.type.technical"), "report_type:TECHNICAL")),
                List.of(new InlineKeyboardButton(messages.get("report.cancel"), "report_cancel")))));
    }

    private void startText(User user, long chatId, ReportType type) {
        save(user, STEP_TEXT, type.name());
        send(chatId, messages.get("report.prompt"), cancelKeyboard());
    }

    private boolean isStep(User user, String step) {
        return sessions.findById(user.getId())
                .filter(session -> CONTEXT.equals(session.getContext()))
                .filter(session -> step.equals(session.getStep()))
                .isPresent();
    }

    private void save(User user, String step, String payload) {
        sessions.save(new BotSession(user.getId(), CONTEXT, step, payload, clock.instant()));
    }

    private static InlineKeyboardMarkup cancelKeyboard() {
        return InlineKeyboardMarkup.of(List.of(List.of(
                new InlineKeyboardButton("Отмена", "report_cancel"))));
    }

    private void send(long chatId, String text, InlineKeyboardMarkup keyboard) {
        try {
            api.sendMessage(chatId, text, keyboard);
        } catch (RuntimeException e) {
            log.warn("Не удалось отправить сообщение обращения chatId={}: {}", chatId, e.getMessage());
        }
    }
}
