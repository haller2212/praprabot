package seraphim.dev.praprabot.report;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.notification.MessageService;
import seraphim.dev.praprabot.notification.OutboxService;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Обращения, жалобы, вопросы и отзывы. Автор — Telegram-пользователь;
 * администратор отвечает и закрывает обращение.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private final ReportRepository reports;
    private final UserRepository users;
    private final AuditService audit;
    private final OutboxService outbox;
    private final MessageService messages;
    private final Clock clock;

    @Transactional
    public Report submit(User author, Long participantId, ReportType type, String text) {
        String normalized = text == null ? "" : text.trim();
        if (normalized.isEmpty() || normalized.length() > 4000) {
            throw new DomainException("Сообщение должно быть текстом от 1 до 4000 символов.");
        }
        return reports.save(new Report(author.getId(), participantId, type, normalized, clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<Report> openReports() {
        return reports.findByStatusOrderByCreatedAtAsc(ReportStatus.NEW).stream()
                .sorted((a, b) -> a.getCreatedAt().compareTo(b.getCreatedAt()))
                .toList();
    }

    /**
     * Последние обращения. Отзывы (REVIEW) получает только владелец или
     * суперадминистратор, поэтому для обычного администратора они исключаются.
     */
    @Transactional(readOnly = true)
    public List<Report> recentReports(boolean includeReviews) {
        return reports.findAll().stream()
                .filter(report -> includeReviews || report.getType() != ReportType.REVIEW)
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .limit(20)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Report> recentReports() {
        return recentReports(true);
    }

    @Transactional(readOnly = true)
    public Optional<Report> find(long id) {
        return reports.findById(id);
    }

    @Transactional
    public Report markInProgress(long reportId, User admin) {
        Report report = require(reportId);
        report.setStatus(ReportStatus.IN_PROGRESS);
        report.setRespondedByUserId(admin.getId());
        report.setUpdatedAt(clock.instant());
        audit.log(admin.getId(), "REPORT_TAKEN", "REPORT", report.getId(), report.getType().name());
        return reports.save(report);
    }

    @Transactional
    public Report answer(long reportId, User admin, String response) {
        String normalized = response == null ? "" : response.trim();
        if (normalized.isEmpty() || normalized.length() > 4000) {
            throw new DomainException("Ответ должен быть текстом от 1 до 4000 символов.");
        }
        Report report = require(reportId);
        Instant now = clock.instant();
        report.setResponse(normalized);
        report.setStatus(ReportStatus.ANSWERED);
        report.setRespondedByUserId(admin.getId());
        report.setRespondedAt(now);
        report.setUpdatedAt(now);
        Report saved = reports.save(report);
        audit.log(admin.getId(), "REPORT_ANSWERED", "REPORT", saved.getId(), saved.getType().name());
        users.findById(saved.getAuthorUserId()).ifPresent(author -> outbox.enqueue(
                author.getTelegramId(), "REPORT_ANSWER",
                messages.get("report.answer_to_author", saved.getId(), normalized),
                "report:" + saved.getId() + ":answer"));
        return saved;
    }

    @Transactional
    public Report close(long reportId, User admin) {
        Report report = require(reportId);
        report.setStatus(ReportStatus.CLOSED);
        report.setRespondedByUserId(admin.getId());
        report.setUpdatedAt(clock.instant());
        Report saved = reports.save(report);
        audit.log(admin.getId(), "REPORT_CLOSED", "REPORT", saved.getId(), saved.getType().name());
        return saved;
    }

    private Report require(long reportId) {
        return reports.findById(reportId)
                .orElseThrow(() -> new DomainException("Обращение #" + reportId + " не найдено."));
    }
}
