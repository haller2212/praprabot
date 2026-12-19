package seraphim.dev.praprabot;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import seraphim.dev.praprabot.admin.AdminService;
import seraphim.dev.praprabot.admin.AdministratorRole;
import seraphim.dev.praprabot.admin.AdministratorService;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.OutboxRepository;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionService;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.report.Report;
import seraphim.dev.praprabot.report.ReportService;
import seraphim.dev.praprabot.report.ReportStatus;
import seraphim.dev.praprabot.report.ReportType;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
@TestPropertySource(properties = {
        "app.game.first-event-start=2030-01-01T00:00:00Z",
        "app.game.timezone=UTC",
        "app.telegram.enabled=false",
        "app.telegram.owner-id=99001",
        "app.scheduler.enabled=false"
})
class AdminFeaturesIntegrationTest {

    private static final AtomicLong TELEGRAM_IDS = new AtomicLong(91_000);
    private static final long OWNER_TELEGRAM_ID = 99_001L;

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private UserRepository users;

    @Autowired
    private ParticipantRepository participants;

    @Autowired
    private EventRepository events;

    @Autowired
    private EventParticipantRepository registrations;

    @Autowired
    private RegionService regionService;

    @Autowired
    private AdministratorService administrators;

    @Autowired
    private AdminService adminService;

    @Autowired
    private ReportService reports;

    @Autowired
    private AuditService audit;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private OutboxRepository outbox;

    private User owner;

    @BeforeEach
    void setUp() {
        owner = users.findByTelegramId(OWNER_TELEGRAM_ID)
                .orElseGet(() -> users.save(new User(OWNER_TELEGRAM_ID, "owner", "Owner", "Admin",
                        Instant.now())));
    }

    @Test
    void ownerAssignsAndRevokesAdministrators() {
        assertThat(administrators.isOwner(OWNER_TELEGRAM_ID)).isTrue();
        assertThat(administrators.isSuperAdmin(OWNER_TELEGRAM_ID)).isTrue();

        administrators.assign(9001L, AdministratorRole.ADMIN, owner);
        assertThat(administrators.roleOf(9001L)).contains(AdministratorRole.ADMIN);
        assertThat(administrators.isSuperAdmin(9001L)).isFalse();

        assertThatThrownBy(() -> administrators.assign(9001L, AdministratorRole.OWNER, owner))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> administrators.assign(9002L, AdministratorRole.ADMIN,
                users.save(new User(9003L, "not-owner", "A", "B", Instant.now()))))
                .isInstanceOf(DomainException.class);

        administrators.revoke(9001L, owner);
        assertThat(administrators.roleOf(9001L)).isEmpty();
        assertThat(audit.latest(20)).extracting(log -> log.getAction())
                .contains("ADMIN_ROLE_ASSIGNED", "ADMIN_ROLE_REVOKED");
    }

    @Test
    void ownerManagesRegions() {
        Region region = regionService.create("Сибирь", owner);
        assertThat(regionService.activeRegions()).extracting(Region::getName).contains("Сибирь");

        regionService.rename(region.getId(), "Восточная Сибирь", owner);
        assertThat(regionService.activeRegions()).extracting(Region::getName).contains("Восточная Сибирь");

        assertThatThrownBy(() -> regionService.create("Центральный", owner))
                .isInstanceOf(DomainException.class);

        regionService.deactivate(region.getId(), owner);
        assertThat(regionService.activeRegions()).extracting(Region::getName)
                .doesNotContain("Восточная Сибирь");
        assertThat(audit.latest(20)).extracting(log -> log.getAction())
                .contains("REGION_CREATED", "REGION_RENAMED", "REGION_DEACTIVATED");
    }

    @Test
    void userReportIsAnsweredAndAudited() {
        User author = users.save(new User(91_555L, "author", "Author", "User", Instant.now()));
        Report report = reports.submit(author, null, ReportType.QUESTION, "Как выбрать пару?");
        assertThat(report.getStatus()).isEqualTo(ReportStatus.NEW);

        Report answered = reports.answer(report.getId(), owner, "Выбери предпочтения в меню.");
        assertThat(answered.getStatus()).isEqualTo(ReportStatus.ANSWERED);
        assertThat(answered.getResponse()).contains("предпочтения");
        assertThat(outbox.findAll()).anyMatch(message ->
                message.getTelegramChatId().equals(author.getTelegramId())
                        && message.getMessageType().equals("REPORT_ANSWER"));
        assertThat(audit.latest(20)).extracting(log -> log.getAction())
                .contains("REPORT_ANSWERED");

        Report closed = reports.close(report.getId(), owner);
        assertThat(closed.getStatus()).isEqualTo(ReportStatus.CLOSED);
    }

    @Test
    void reviewsAreVisibleOnlyToSuperAdmin() {
        User author = users.save(new User(91_556L, "reviewer", "Review", "User", Instant.now()));
        Report review = reports.submit(author, null, ReportType.REVIEW, "Спасибо за условие!");
        reports.submit(author, null, ReportType.QUESTION, "Когда следующий старт?");

        assertThat(reports.recentReports(false)).extracting(Report::getType)
                .contains(ReportType.QUESTION)
                .doesNotContain(ReportType.REVIEW);
        assertThat(reports.recentReports(true)).flatExtracting(Report::getType)
                .contains(ReportType.REVIEW);
        assertThat(reports.recentReports(true)).extracting(Report::getId).contains(review.getId());
    }

    @Test
    void adminFindsAndEditsParticipant() {
        GameEvent event = createEvent();
        Participant participant = createParticipants(event, 1).getFirst();

        assertThat(adminService.searchParticipants("Админ")).extracting(Participant::getId)
                .contains(participant.getId());
        assertThat(adminService.participantDetails(participant.getId())).isPresent();

        adminService.updateContact(participant.getId(), "+7 900 111-22-33", owner);
        adminService.updateCrossConsent(participant.getId(), false, owner);
        Region region = regionService.activeRegions().stream()
                .filter(candidate -> !candidate.getId().equals(participant.getRegion().getId()))
                .findFirst().orElseThrow();
        adminService.updateRegion(participant.getId(), region.getId(), owner);

        Participant updated = participants.findById(participant.getId()).orElseThrow();
        assertThat(updated.getContact()).isEqualTo("+7 900 111-22-33");
        assertThat(updated.isCrossRegionConsent()).isFalse();
        assertThat(updated.getRegion().getId()).isEqualTo(region.getId());
        assertThat(audit.latest(20)).extracting(log -> log.getAction())
                .contains("PARTICIPANT_CONTACT_UPDATED", "PARTICIPANT_REGION_UPDATED");
    }

    @Test
    void adminCreatesManualPairWarnsAndDissolvesIt() {
        GameEvent event = createEvent();
        List<Participant> created = createParticipants(event, 2);
        Pair pair = adminService.createManualPair(created.get(0).getId(), created.get(1).getId(), owner);

        assertThat(pair.getStatus()).isEqualTo(PairStatus.PENDING);
        assertThat(registrations.findByEventIdAndParticipantId(event.getId(), created.get(0).getId())
                .orElseThrow().getStatus()).isEqualTo(ParticipantStatus.MATCHED);
        assertThatThrownBy(() -> adminService.createManualPair(
                created.get(0).getId(), created.get(1).getId(), owner))
                .isInstanceOf(DomainException.class);

        adminService.warnParticipant(created.get(0).getId(), "Пожалуйста, будь внимательнее.", owner);
        long participantTelegramId = created.get(0).getTelegramAccount().getTelegramId();
        assertThat(outbox.findAll()).anyMatch(message ->
                message.getTelegramChatId().equals(participantTelegramId));

        Pair dissolved = adminService.dissolvePair(pair.getId(), owner);
        assertThat(dissolved.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(registrations.findByEventIdAndParticipantId(event.getId(), created.get(0).getId())
                .orElseThrow().getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(adminService.setCrossRegion(event.getId(), false, owner).isCrossRegionEnabled()).isFalse();
        assertThat(audit.latest(20)).extracting(log -> log.getAction())
                .contains("PAIR_CREATED_MANUALLY", "PARTICIPANT_WARNED", "PAIR_DISSOLVED_MANUALLY");
    }

    private GameEvent createEvent() {
        Instant now = Instant.now();
        return events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(1))), "UTC", EventStatus.ACTIVE, now));
    }

    private List<Participant> createParticipants(GameEvent event, int count) {
        Instant now = Instant.now();
        Region region = regionService.activeRegions().stream()
                .filter(candidate -> candidate.getName().equals("Центральный"))
                .findFirst().orElseThrow();
        List<Participant> created = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            User user = users.save(new User(TELEGRAM_IDS.incrementAndGet(),
                    "admin-participant-" + TELEGRAM_IDS.get(), "Админ", "Тест", now));
            Participant participant = participants.save(new Participant("Тест" + TELEGRAM_IDS.get(),
                    "Админ", null, region, "contact", true, user, user, now));
            registrations.save(new EventParticipant(event, participant, now));
            created.add(participant);
        }
        return created;
    }
}
