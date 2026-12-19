package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.audit.AuditLog;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionService;
import seraphim.dev.praprabot.report.Report;
import seraphim.dev.praprabot.report.ReportService;
import seraphim.dev.praprabot.report.ReportStatus;
import seraphim.dev.praprabot.telegram.InlineKeyboardButton;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.telegram.TelegramApi;
import seraphim.dev.praprabot.user.UserRepository;
import seraphim.dev.praprabot.user.User;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Административные команды и кнопки. Доступ проверяется по роли в БД.
 */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
@RequiredArgsConstructor
public class AdminCommandHandler {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Set<String> COMMANDS = Set.of(
            "/admin", "/reports", "/report_take", "/report_answer", "/report_close",
            "/admins", "/grant", "/revoke",
            "/regions", "/region_add", "/region_rename", "/region_off",
            "/find", "/show", "/set_contact", "/set_region", "/set_cross",
            "/pair", "/unpair", "/warn", "/event_cross", "/audit");

    private final AdminService adminService;
    private final AdministratorService administratorService;
    private final RegionService regionService;
    private final ReportService reportService;
    private final AuditService auditService;
    private final UserRepository users;
    private final TelegramApi api;
    private final GameProperties gameProperties;

    public boolean isAdmin(User user) {
        return administratorService.isAdmin(user.getTelegramId());
    }

    public boolean handleCommand(User user, long chatId, String text) {
        if (text == null || !text.startsWith("/")) {
            return false;
        }
        String command = text.trim().split("\\s+")[0];
        if (!COMMANDS.contains(command)) {
            return false;
        }
        if (!isAdmin(user)) {
            send(chatId, "Недостаточно прав.");
            return true;
        }
        try {
            switch (command) {
                case "/admin" -> send(chatId, "Админ-панель. Выбери действие:", adminKeyboard());
                case "/reports" -> send(chatId, reportsText(isSuperAdmin(user)), adminKeyboard());
                case "/report_take" -> {
                    Report pending = requireReport(parseId(args(text)));
                    requireReportAccess(pending, user);
                    Report report = reportService.markInProgress(pending.getId(), user);
                    send(chatId, "Обращение #" + report.getId() + " взято в работу.", adminKeyboard());
                }
                case "/report_answer" -> {
                    String value = args(text);
                    int space = value.indexOf(' ');
                    if (space <= 0) {
                        send(chatId, "Формат: /report_answer <id> <текст>");
                    } else {
                        Report pending = requireReport(parseId(value.substring(0, space)));
                        requireReportAccess(pending, user);
                        Report report = reportService.answer(
                                pending.getId(), user, value.substring(space + 1));
                        send(chatId, "Ответ по обращению #" + report.getId() + " отправлен автору.",
                                adminKeyboard());
                    }
                }
                case "/report_close" -> {
                    Report pending = requireReport(parseId(args(text)));
                    requireReportAccess(pending, user);
                    Report report = reportService.close(pending.getId(), user);
                    send(chatId, "Обращение #" + report.getId() + " закрыто.", adminKeyboard());
                }
                case "/admins" -> {
                    requireOwner(user);
                    send(chatId, adminsText(), adminKeyboard());
                }
                case "/grant" -> {
                    requireOwner(user);
                    String[] parts = args(text).split("\\s+");
                    if (parts.length != 2) {
                        send(chatId, "Формат: /grant <telegramId> <ADMIN|SUPERADMIN>");
                    } else {
                        AdministratorRole role = AdministratorRole.valueOf(parts[1].toUpperCase());
                        Administrator saved = administratorService.assign(
                                Long.parseLong(parts[0]), role, user);
                        send(chatId, "Назначено: " + saved.getTelegramId() + " — " + saved.getRole(),
                                adminKeyboard());
                    }
                }
                case "/revoke" -> {
                    requireOwner(user);
                    long telegramId = parseId(args(text));
                    administratorService.revoke(telegramId, user);
                    send(chatId, "Администратор " + telegramId + " снят.", adminKeyboard());
                }
                case "/regions" -> {
                    requireSuperAdmin(user);
                    send(chatId, regionsText(), adminKeyboard());
                }
                case "/region_add" -> {
                    requireSuperAdmin(user);
                    Region region = regionService.create(args(text), user);
                    send(chatId, "Регион создан: #" + region.getId() + " " + region.getName(), adminKeyboard());
                }
                case "/region_rename" -> {
                    requireSuperAdmin(user);
                    String value = args(text);
                    int space = value.indexOf(' ');
                    if (space <= 0) {
                        send(chatId, "Формат: /region_rename <id> <название>");
                    } else {
                        Region region = regionService.rename(
                                parseId(value.substring(0, space)), value.substring(space + 1), user);
                        send(chatId, "Регион переименован: #" + region.getId() + " " + region.getName(),
                                adminKeyboard());
                    }
                }
                case "/region_off" -> {
                    requireSuperAdmin(user);
                    Region region = regionService.deactivate(parseId(args(text)), user);
                    send(chatId, "Регион отключён: #" + region.getId() + " " + region.getName(), adminKeyboard());
                }
                case "/find" -> send(chatId, findText(args(text)), adminKeyboard());
                case "/show" -> send(chatId, participantText(parseId(args(text))), adminKeyboard());
                case "/set_contact" -> {
                    String value = args(text);
                    int space = value.indexOf(' ');
                    if (space <= 0) {
                        send(chatId, "Формат: /set_contact <participantId> <контакт>");
                    } else {
                        adminService.updateContact(parseId(value.substring(0, space)),
                                value.substring(space + 1), user);
                        send(chatId, "Контакт обновлён.", adminKeyboard());
                    }
                }
                case "/set_region" -> {
                    String[] parts = args(text).split("\\s+");
                    if (parts.length != 2) {
                        send(chatId, "Формат: /set_region <participantId> <regionId>");
                    } else {
                        adminService.updateRegion(Long.parseLong(parts[0]), Long.parseLong(parts[1]), user);
                        send(chatId, "Регион участника обновлён.", adminKeyboard());
                    }
                }
                case "/set_cross" -> {
                    String[] parts = args(text).split("\\s+");
                    if (parts.length != 2) {
                        send(chatId, "Формат: /set_cross <participantId> <on|off>");
                    } else {
                        adminService.updateCrossConsent(Long.parseLong(parts[0]), parseOnOff(parts[1]), user);
                        send(chatId, "Согласие на межрегиональную пару обновлено.", adminKeyboard());
                    }
                }
                case "/pair" -> {
                    String[] parts = args(text).split("\\s+");
                    if (parts.length != 2) {
                        send(chatId, "Формат: /pair <participantId1> <participantId2>");
                    } else {
                        Pair pair = adminService.createManualPair(
                                Long.parseLong(parts[0]), Long.parseLong(parts[1]), user);
                        send(chatId, "Пара #" + pair.getId() + " создана вручную.", adminKeyboard());
                    }
                }
                case "/unpair" -> {
                    Pair pair = adminService.dissolvePair(parseId(args(text)), user);
                    send(chatId, "Пара #" + pair.getId() + " отменена.", adminKeyboard());
                }
                case "/warn" -> {
                    String value = args(text);
                    int space = value.indexOf(' ');
                    if (space <= 0) {
                        send(chatId, "Формат: /warn <participantId> <текст>");
                    } else {
                        adminService.warnParticipant(parseId(value.substring(0, space)),
                                value.substring(space + 1), user);
                        send(chatId, "Предупреждение отправлено.", adminKeyboard());
                    }
                }
                case "/event_cross" -> {
                    String[] parts = args(text).split("\\s+");
                    if (parts.length != 2) {
                        send(chatId, "Формат: /event_cross <eventId> <on|off>");
                    } else {
                        GameEvent event = adminService.setCrossRegion(
                                Long.parseLong(parts[0]), parseOnOff(parts[1]), user);
                        send(chatId, "Межрегиональные пары для условия #" + event.getId() + ": "
                                + (event.isCrossRegionEnabled() ? "включены" : "выключены"), adminKeyboard());
                    }
                }
                case "/audit" -> {
                    requireSuperAdmin(user);
                    send(chatId, auditText(), adminKeyboard());
                }
                default -> send(chatId, "Неизвестная команда.", adminKeyboard());
            }
        } catch (DomainException | IllegalArgumentException e) {
            send(chatId, e.getMessage());
        }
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
            case "admin_reports" -> reply(chatId, messageId, reportsText(isSuperAdmin(user)), adminKeyboard());
            case "admin_audit" -> reply(chatId, messageId,
                    administratorService.isSuperAdmin(user.getTelegramId()) ? auditText()
                            : "Журнал доступен владельцу и суперадминистратору.", adminKeyboard());
            case "admin_admins" -> reply(chatId, messageId,
                    administratorService.isOwner(user.getTelegramId()) ? adminsText()
                            : "Список администраторов доступен владельцу.", adminKeyboard());
            case "admin_regions" -> reply(chatId, messageId,
                    administratorService.isSuperAdmin(user.getTelegramId()) ? regionsText()
                            : "Регионы доступны владельцу и суперадминистратору.", adminKeyboard());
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

    private String reportsText(boolean includeReviews) {
        List<Report> reports = reportService.recentReports(includeReviews);
        if (reports.isEmpty()) {
            return "Обращений нет.";
        }
        String lines = reports.stream()
                .map(report -> "#" + report.getId() + " [" + report.getStatus() + "] "
                        + report.getType() + " — " + (report.getText().length() > 100
                        ? report.getText().substring(0, 100) + "…" : report.getText())
                        + " (автор: " + authorLabel(report) + ")")
                .collect(Collectors.joining("\n"));
        return "Обращения (последние):\n\n" + lines
                + "\n\n/report_take <id>\n/report_answer <id> <текст>\n/report_close <id>";
    }

    private String authorLabel(Report report) {
        return users.findById(report.getAuthorUserId())
                .map(author -> author.getUsername() != null && !author.getUsername().isBlank()
                        ? "@" + author.getUsername() : String.valueOf(author.getTelegramId()))
                .orElse("id " + report.getAuthorUserId());
    }

    private Report requireReport(long reportId) {
        return reportService.find(reportId)
                .orElseThrow(() -> new DomainException("Обращение #" + reportId + " не найдено."));
    }

    private void requireReportAccess(Report report, User user) {
        if (report.getType() == seraphim.dev.praprabot.report.ReportType.REVIEW && !isSuperAdmin(user)) {
            throw new DomainException("Отзывы доступны только владельцу и суперадминистратору.");
        }
    }

    private boolean isSuperAdmin(User user) {
        return administratorService.isSuperAdmin(user.getTelegramId());
    }

    private String adminsText() {
        List<Administrator> admins = administratorService.list();
        if (admins.isEmpty()) {
            return "Администраторы не назначены.";
        }
        return "Администраторы:\n\n" + admins.stream()
                .map(admin -> admin.getTelegramId() + " — " + admin.getRole())
                .collect(Collectors.joining("\n"));
    }

    private String regionsText() {
        List<Region> regions = regionService.allRegions();
        if (regions.isEmpty()) {
            return "Регионы не настроены.";
        }
        return "Регионы:\n\n" + regions.stream()
                .map(region -> "#" + region.getId() + " " + region.getName()
                        + (region.isActive() ? "" : " (отключён)"))
                .collect(Collectors.joining("\n"));
    }

    private String findText(String query) {
        List<Participant> found = adminService.searchParticipants(query);
        if (found.isEmpty()) {
            return "Участники не найдены.";
        }
        return "Найдено (participantId):\n\n" + found.stream()
                .map(participant -> "#" + participant.getId() + " " + participant.fullName()
                        + " — " + (participant.getRegion() != null
                        ? participant.getRegion().getName() : "регион не указан"))
                .collect(Collectors.joining("\n"));
    }

    private String participantText(long participantId) {
        AdminParticipantDetails details = adminService.participantDetails(participantId)
                .orElseThrow(() -> new DomainException("Участник не найден."));
        Participant participant = details.participant();
        return "Участник #" + participant.getId() + "\n"
                + "ФИО: " + participant.fullName() + "\n"
                + "Регион: " + details.regionName() + "\n"
                + "Контакт: " + participant.getContact() + "\n"
                + "Межрегиональная пара: " + (participant.isCrossRegionConsent() ? "да" : "нет") + "\n"
                + "Приоритет ожидания: " + participant.getWaitingPriority() + "\n"
                + "Пропуски: " + participant.getMissedConditions() + "\n"
                + "Активных регистраций: " + details.activeRegistrations() + "\n"
                + "Примечание: " + (participant.getDistinguishingNote() == null
                ? "—" : participant.getDistinguishingNote());
    }

    private String auditText() {
        List<AuditLog> logs = auditService.latest(15);
        if (logs.isEmpty()) {
            return "Журнал аудита пуст.";
        }
        return "Последние действия:\n\n" + logs.stream()
                .map(log -> DATE_FORMAT.format(log.getCreatedAt().atZone(gameProperties.zoneId()))
                        + " " + log.getAction() + " " + log.getEntityType() + "#" + log.getEntityId()
                        + (log.getDetails() != null ? " — " + log.getDetails() : ""))
                .collect(Collectors.joining("\n"));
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
                .map(participant -> "• #" + participant.userId() + " " + participant.name()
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
                .map(pair -> "• #" + pair.pairId() + " " + pair.first() + " ↔ " + pair.second()
                        + " — " + pair.status())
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
                        new InlineKeyboardButton("Обращения", "admin_reports")),
                List.of(
                        new InlineKeyboardButton("Регионы", "admin_regions"),
                        new InlineKeyboardButton("Аудит", "admin_audit")),
                List.of(
                        new InlineKeyboardButton("Администраторы", "admin_admins"),
                        new InlineKeyboardButton("Отменить событие", "admin_cancel_ask")),
                List.of(new InlineKeyboardButton("В меню", "menu"))));
    }

    private void requireOwner(User user) {
        if (!administratorService.isOwner(user.getTelegramId())) {
            throw new DomainException("Команда доступна только владельцу.");
        }
    }

    private void requireSuperAdmin(User user) {
        if (!administratorService.isSuperAdmin(user.getTelegramId())) {
            throw new DomainException("Команда доступна владельцу и суперадминистратору.");
        }
    }

    private static String args(String text) {
        String trimmed = text.trim();
        int space = trimmed.indexOf(' ');
        return space < 0 ? "" : trimmed.substring(space + 1).trim();
    }

    private static long parseId(String value) {
        return Long.parseLong(value.trim().split("\\s+")[0]);
    }

    private static boolean parseOnOff(String value) {
        if (value.equalsIgnoreCase("on") || value.equalsIgnoreCase("true")) {
            return true;
        }
        if (value.equalsIgnoreCase("off") || value.equalsIgnoreCase("false")) {
            return false;
        }
        throw new IllegalArgumentException("Ожидается on или off.");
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
