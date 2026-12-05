package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.admin.AdminService;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.telegram.InlineKeyboardButton;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.telegram.TelegramApi;
import seraphim.dev.praprabot.user.User;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Административные команды и кнопки. Доступ проверяется по Telegram ID из
 * конфигурации.
 */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
@RequiredArgsConstructor
public class AdminCommandHandler {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final AdminService adminService;
    private final TelegramProperties telegramProperties;
    private final TelegramApi api;
    private final GameProperties gameProperties;

    public boolean isAdmin(User user) {
        return telegramProperties.isAdmin(user.getTelegramId());
    }

    public boolean handleCommand(User user, long chatId, String text) {
        if (!text.startsWith("/admin")) {
            return false;
        }
        if (!isAdmin(user)) {
            send(chatId, "Недостаточно прав.");
            return true;
        }
        send(chatId, "Админ-панель. Выбери действие:", adminKeyboard());
        return true;
    }

    public boolean handleCallback(User user, long chatId, Long messageId, String data) {
        if (!data.startsWith("admin_")) {
            return false;
        }
        if (!isAdmin(user)) {
            send(chatId, "Недостаточно прав.");
            return true;
        }

        switch (data) {
            case "admin_status" -> reply(chatId, messageId, statusText(), adminKeyboard());
            case "admin_participants" -> reply(chatId, messageId, participantsText(), adminKeyboard());
            case "admin_pairs" -> reply(chatId, messageId, pairsText(), adminKeyboard());
            case "admin_stats" -> reply(chatId, messageId, statsText(), adminKeyboard());
            case "admin_events" -> reply(chatId, messageId, historyText(), adminKeyboard());
            case "admin_cancel_ask" -> reply(chatId, messageId,
                    "Отменить текущее событие? Действие необратимо: пары будут распущены, "
                            + "участники получат уведомление.",
                    InlineKeyboardMarkup.of(List.of(List.of(
                            new InlineKeyboardButton("Да, отменить", "admin_cancel_confirm"),
                            new InlineKeyboardButton("Нет, назад", "admin_menu")))));
            case "admin_cancel_confirm" -> {
                GameEvent cancelled = adminService.cancelCurrentEvent();
                reply(chatId, messageId, "Событие #" + cancelled.getId() + " отменено.", adminKeyboard());
            }
            case "admin_menu" -> reply(chatId, messageId, "Админ-панель. Выбери действие:", adminKeyboard());
            default -> reply(chatId, messageId, "Неизвестная административная команда.", adminKeyboard());
        }
        return true;
    }

    private String statusText() {
        Optional<AdminEventView> view = adminService.currentEvent();
        if (view.isEmpty()) {
            return "Сейчас нет активного события.";
        }
        AdminEventView status = view.get();
        GameEvent event = status.event();
        return "Событие #" + event.getId() + "\n"
                + "Статус: " + event.getStatus() + ", этап: " + status.stage() + "\n"
                + "Начало: " + DATE_FORMAT.format(event.getStartAt().atZone(gameProperties.zoneId())) + "\n"
                + "Конец: " + DATE_FORMAT.format(event.getEndAt().atZone(gameProperties.zoneId())) + "\n"
                + "Регистрация открыта: "
                + DATE_FORMAT.format(event.getRegistrationOpenAt().atZone(gameProperties.zoneId())) + "\n\n"
                + "Участники: всего " + status.registered() + ", в парах " + status.matched()
                + ", подтверждено " + status.confirmed() + ", без пары " + status.withoutPair() + "\n"
                + "Пары: ожидают " + status.pendingPairs() + ", подтверждено " + status.confirmedPairs()
                + ", распущено " + status.dissolvedPairs();
    }

    private String participantsText() {
        Optional<AdminEventView> view = adminService.currentEvent();
        if (view.isEmpty()) {
            return "Сейчас нет активного события.";
        }
        long eventId = view.get().event().getId();
        List<AdminParticipant> participants = adminService.participants(eventId);
        if (participants.isEmpty()) {
            return "В событии #" + eventId + " пока нет участников.";
        }
        String lines = participants.stream()
                .map(participant -> "• " + participant.name()
                        + " — " + participant.status()
                        + (participant.priority() ? " (приоритет)" : ""))
                .collect(Collectors.joining("\n"));
        return "Участники события #" + eventId + ":\n\n" + lines;
    }

    private String pairsText() {
        Optional<AdminEventView> view = adminService.currentEvent();
        if (view.isEmpty()) {
            return "Сейчас нет активного события.";
        }
        long eventId = view.get().event().getId();
        List<AdminPair> pairs = adminService.pairs(eventId);
        if (pairs.isEmpty()) {
            return "В событии #" + eventId + " пока нет пар.";
        }
        String lines = pairs.stream()
                .map(pair -> "• " + pair.first() + " ↔ " + pair.second() + " — " + pair.status())
                .collect(Collectors.joining("\n"));
        return "Пары события #" + eventId + ":\n\n" + lines;
    }

    private String statsText() {
        Optional<AdminEventView> view = adminService.currentEvent();
        if (view.isEmpty()) {
            return "Сейчас нет активного события.";
        }
        AdminEventView status = view.get();
        return "Статистика события #" + status.event().getId() + ":\n\n"
                + "Зарегистрировано: " + status.registered() + "\n"
                + "Ожидают подтверждения: " + status.matched() + "\n"
                + "Подтвердили пару: " + status.confirmed() + "\n"
                + "Без пары: " + status.withoutPair() + "\n"
                + "Пар в ожидании: " + status.pendingPairs() + "\n"
                + "Пар подтверждено: " + status.confirmedPairs() + "\n"
                + "Пар распущено: " + status.dissolvedPairs();
    }

    private String historyText() {
        List<AdminEventView> events = adminService.recentEvents(5);
        if (events.isEmpty()) {
            return "Событий пока нет.";
        }
        String lines = events.stream()
                .map(view -> "#" + view.event().getId()
                        + " " + DATE_FORMAT.format(view.event().getStartAt().atZone(gameProperties.zoneId()))
                        + " — " + view.event().getStatus())
                .collect(Collectors.joining("\n"));
        return "Последние события:\n\n" + lines;
    }

    private InlineKeyboardMarkup adminKeyboard() {
        return InlineKeyboardMarkup.of(List.of(
                List.of(
                        new InlineKeyboardButton("Состояние", "admin_status"),
                        new InlineKeyboardButton("Участники", "admin_participants")),
                List.of(
                        new InlineKeyboardButton("Пары", "admin_pairs"),
                        new InlineKeyboardButton("Статистика", "admin_stats")),
                List.of(
                        new InlineKeyboardButton("История", "admin_events"),
                        new InlineKeyboardButton("Отменить событие", "admin_cancel_ask")),
                List.of(new InlineKeyboardButton("В меню", "menu"))));
    }

    private void reply(long chatId, Long messageId, String text, InlineKeyboardMarkup keyboard) {
        if (messageId != null) {
            try {
                api.editMessageText(chatId, messageId, text, keyboard);
                return;
            } catch (RuntimeException ignored) {
                // сообщение могло устареть — отправим новое
            }
        }
        send(chatId, text, keyboard);
    }

    private void send(long chatId, String text) {
        send(chatId, text, null);
    }

    private void send(long chatId, String text, InlineKeyboardMarkup keyboard) {
        try {
            api.sendMessage(chatId, text, keyboard);
        } catch (RuntimeException ignored) {
            // ошибка доставки уже залогирована транспортом
        }
    }
}
