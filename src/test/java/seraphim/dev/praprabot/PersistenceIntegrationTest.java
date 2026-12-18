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
import seraphim.dev.praprabot.matching.MatchingResult;
import seraphim.dev.praprabot.matching.MatchingService;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.preference.Preference;
import seraphim.dev.praprabot.preference.PreferenceRepository;
import seraphim.dev.praprabot.preference.PreferenceService;
import seraphim.dev.praprabot.preference.PreferenceSummary;
import seraphim.dev.praprabot.preference.PreferenceValue;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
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
    private EventParticipantRepository registrations;

    @Autowired
    private ParticipantRepository participants;

    @Autowired
    private RegionRepository regions;

    @Autowired
    private PairRepository pairs;

    @Autowired
    private PreferenceRepository preferences;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private PreferenceService preferenceService;

    @Autowired
    private MatchingService matchingService;

    @Test
    void appliesSchemaThroughFlyway() {
        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'",
                String.class);

        assertThat(tables).contains(
                "users", "events", "event_participants", "preferences", "pairs",
                "pair_confirmations", "processed_updates", "outbox_messages",
                "event_stage_executions", "regions", "participants", "administrators",
                "bot_sessions", "reports", "audit_log", "event_list_versions",
                "event_list_entries", "flyway_schema_history");

        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success", Integer.class);
        assertThat(applied).isNotNull().isGreaterThan(0);
    }

    @Test
    void allowsOnlyOneActivePairPerParticipant() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.plus(Duration.ofDays(30))), "UTC", EventStatus.SCHEDULED, now));
        Participant first = saveParticipant(saveUser(1001L, "first"));
        Participant second = saveParticipant(saveUser(1002L, "second"));
        Participant third = saveParticipant(saveUser(1003L, "third"));

        pairs.saveAndFlush(Pair.pending(event.getId(), first.getId(), second.getId(), now));

        assertThatThrownBy(() -> pairs.saveAndFlush(
                Pair.pending(event.getId(), first.getId(), third.getId(), now)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void registersParticipantForOpenEvent() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.plus(Duration.ofHours(5))), "UTC", EventStatus.SCHEDULED, now));
        Participant participant = saveParticipant(saveUser(2001L, "registered"));

        RegistrationResult result = registrationService.register(participant);

        assertThat(result.changed()).isTrue();
        assertThat(result.participant().getId()).isNotNull();
        assertThat(result.participant().getStatus()).isEqualTo(ParticipantStatus.REGISTERED);
        assertThat(registrations.findByEventIdAndParticipantId(event.getId(), participant.getId())).isPresent();
    }

    @Test
    void refusesRegistrationAfterEventStarted() {
        Instant now = Instant.now();
        events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(1))), "UTC", EventStatus.ACTIVE, now));
        Participant participant = saveParticipant(saveUser(2002L, "late"));

        assertThatThrownBy(() -> registrationService.register(participant))
                .isInstanceOf(RegistrationClosedException.class);
    }

    @Test
    void savesPreferencesWithinFirstDay() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.minus(Duration.ofHours(1))), "UTC", EventStatus.ACTIVE, now));
        Participant first = saveParticipant(saveUser(3001L, "pref-one"));
        Participant second = saveParticipant(saveUser(3002L, "pref-two"));
        registrations.save(new EventParticipant(event, first, now));
        registrations.save(new EventParticipant(event, second, now));

        PreferenceSummary summary = preferenceService.replacePreferences(
                first, Set.of(second.getId()), Set.of());

        assertThat(summary.positiveTargets()).containsExactly(second.getId());
        assertThat(preferences.findByEventIdAndParticipantId(event.getId(), first.getId())).hasSize(1);
    }

    @Test
    void computesMatchingWithWaitingPriority() {
        Instant now = Instant.now();
        GameEvent event = events.save(GameEvent.schedule(
                EventTimeline.startingAt(now.plus(Duration.ofDays(40))), "UTC", EventStatus.SCHEDULED, now));
        Participant first = saveParticipant(saveUser(4001L, "match-one"));
        Participant second = saveParticipant(saveUser(4002L, "match-two"));
        Participant priority = saveParticipant(saveUser(4003L, "match-three"));
        priority.setWaitingPriority(1);
        participants.save(priority);
        registrations.save(new EventParticipant(event, first, now));
        registrations.save(new EventParticipant(event, second, now));
        registrations.save(new EventParticipant(event, priority, now));
        preferences.save(new Preference(
                event.getId(), first.getId(), second.getId(), PreferenceValue.POSITIVE, now));

        MatchingResult result = matchingService.computeForEvent(event);

        assertThat(result.pairs()).hasSize(1);
        assertThat(result.pairs().getFirst().involves(priority.getId())).isTrue();
    }

    private User saveUser(long telegramId, String username) {
        Instant now = Instant.now();
        return users.save(new User(telegramId, username, "First", "Last", now));
    }

    private Participant saveParticipant(User user) {
        Region region = regions.findByNameIgnoreCase("Центральный").orElseThrow();
        Instant now = Instant.now();
        return participants.save(new Participant("Last" + user.getTelegramId(),
                "First" + user.getTelegramId(), null, region, "contact-" + user.getTelegramId(),
                true, user, user, now));
    }
}
