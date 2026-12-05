package seraphim.dev.praprabot;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import seraphim.dev.praprabot.common.exception.RegistrationClosedException;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.matching.MatchingEdge;
import seraphim.dev.praprabot.matching.MatchingResult;
import seraphim.dev.praprabot.matching.MatchingService;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairRestriction;
import seraphim.dev.praprabot.pair.PairRestrictionRepository;
import seraphim.dev.praprabot.pair.RestrictionReason;
import seraphim.dev.praprabot.preference.Preference;
import seraphim.dev.praprabot.preference.PreferenceValue;
import seraphim.dev.praprabot.preference.PreferenceRepository;
import seraphim.dev.praprabot.preference.PreferenceService;
import seraphim.dev.praprabot.preference.PreferenceSummary;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.PrioritySource;
import seraphim.dev.praprabot.registration.RegistrationResult;
import seraphim.dev.praprabot.registration.RegistrationService;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Проверяет реальную схему PostgreSQL: Flyway, валидацию JPA-маппинга и
 * ограничения целостности. Пропускается, если Docker недоступен.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
@TestPropertySource(properties = {
        "app.game.first-event-start=2030-01-01T00:00:00Z",
        "app.game.timezone=UTC",
        "app.telegram.enabled=false",
        "app.scheduler.enabled=false"
})
class PersistenceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private EventRepository events;

    @Autowired
    private EventParticipantRepository participants;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private PreferenceRepository preferences;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private PreferenceService preferenceService;

    @Autowired
    private PairRestrictionRepository restrictions;

    @Autowired
    private MatchingService matchingService;

    @Test
    void appliesSchemaThroughFlyway() {
        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'",
                String.class);

        assertThat(tables).contains(
                "users", "events", "event_participants", "preferences", "pairs",
                "pair_confirmations", "pair_restrictions", "processed_updates",
                "outbox_messages", "event_stage_executions", "flyway_schema_history");

        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success", Integer.class);
        assertThat(applied).isNotNull().isGreaterThan(0);
    }

    @Test
    void allowsOnlyOneActivePairPerParticipant() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.plus(Duration.ofDays(30))), "UTC", EventStatus.SCHEDULED, now));
        User first = saveUser(1001L, "first");
        User second = saveUser(1002L, "second");
        User third = saveUser(1003L, "third");

        pairs.saveAndFlush(Pair.pending(event.getId(), first.getId(), second.getId(), now));

        assertThatThrownBy(() -> pairs.saveAndFlush(
                Pair.pending(event.getId(), first.getId(), third.getId(), now)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void registersParticipantForOpenEvent() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.plus(Duration.ofHours(1))), "UTC", EventStatus.SCHEDULED, now));
        User user = saveUser(2001L, "registered");

        RegistrationResult result = registrationService.register(user);

        assertThat(result.changed()).isTrue();
        assertThat(result.participant().getId()).isNotNull();
        assertThat(result.participant().getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(participants.findByEventIdAndUserId(event.getId(), user.getId())).isPresent();
    }

    @Test
    void refusesRegistrationAfterEventStarted() {
        Instant now = Instant.now();
        events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(1))), "UTC", EventStatus.ACTIVE, now));
        User user = saveUser(2002L, "late");

        assertThatThrownBy(() -> registrationService.register(user))
                .isInstanceOf(RegistrationClosedException.class);
    }

    @Test
    void savesPreferencesWithinFirstDay() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(1))), "UTC", EventStatus.ACTIVE, now));
        User first = saveUser(3001L, "pref-one");
        User second = saveUser(3002L, "pref-two");
        participants.save(new EventParticipant(event, first, null, now));
        participants.save(new EventParticipant(event, second, null, now));

        PreferenceSummary summary = preferenceService.replacePreferences(
                first, Set.of(second.getId()), Set.of());

        assertThat(summary.positiveTargets()).containsExactly(second.getId());
        assertThat(preferences.findByEventIdAndUserId(event.getId(), first.getId())).hasSize(1);
    }

    @Test
    void computesMatchingRespectingPriorityAndRestrictions() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.plus(Duration.ofDays(40))), "UTC", EventStatus.SCHEDULED, now));
        User first = saveUser(4001L, "match-one");
        User second = saveUser(4002L, "match-two");
        User priority = saveUser(4003L, "match-three");
        participants.save(new EventParticipant(event, first, null, now));
        participants.save(new EventParticipant(event, second, null, now));
        participants.save(new EventParticipant(
                event, priority, PrioritySource.WITHOUT_PAIR_AT_DEADLINE, now));
        restrictions.save(PairRestriction.between(
                event.getId(), first.getId(), second.getId(), RestrictionReason.DECLINED, now));
        preferences.save(new Preference(
                event.getId(), first.getId(), second.getId(), PreferenceValue.POSITIVE, now));

        MatchingResult result = matchingService.computeForEvent(event);

        assertThat(result.pairs()).hasSize(1);
        assertThat(result.pairs().getFirst().involves(priority.getId())).isTrue();
        assertThat(result.pairs()).doesNotContain(
                new MatchingEdge(first.getId(), second.getId()));
    }

    private User saveUser(long telegramId, String username) {
        Instant now = Instant.now();
        return users.save(new User(telegramId, username, "First", "Last", now));
    }
}
