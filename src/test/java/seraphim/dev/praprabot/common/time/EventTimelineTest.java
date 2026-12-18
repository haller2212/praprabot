package seraphim.dev.praprabot.common.time;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class EventTimelineTest {

    private static final Instant START = Instant.parse("2026-12-25T21:00:00Z");
    private final EventTimeline timeline = EventTimeline.startingAt(START);

    @Test
    void computesAllBoundaries() {
        assertThat(timeline.endAt()).isEqualTo(START.plus(Duration.ofDays(14)));
        assertThat(timeline.registrationOpenAt()).isEqualTo(START.minus(Duration.ofDays(7).plusHours(4)));
        assertThat(timeline.registrationCloseAt()).isEqualTo(START.minus(Duration.ofHours(4)));
        assertThat(timeline.preferencesDeadline()).isEqualTo(START.plus(Duration.ofHours(15)));
        assertThat(timeline.secondMatchingAt()).isEqualTo(START.plus(Duration.ofHours(20)));
        assertThat(timeline.reminderAt()).isEqualTo(START.plus(Duration.ofHours(33)));
        assertThat(timeline.lastMatchingAt()).isEqualTo(START.plus(Duration.ofHours(35)));
        assertThat(timeline.matchingDeadline()).isEqualTo(START.plus(Duration.ofHours(39)));
        assertThat(timeline.weekReminderAt()).isEqualTo(START.plus(Duration.ofDays(7).plusHours(12)));
        assertThat(timeline.feedbackAt()).isEqualTo(START.plus(Duration.ofDays(13).plusHours(20)));
    }

    @Test
    void registrationWindowIsFromFridayToFriday() {
        assertThat(timeline.isRegistrationOpenAt(timeline.registrationOpenAt())).isTrue();
        assertThat(timeline.isRegistrationOpenAt(timeline.registrationOpenAt().minusSeconds(1))).isFalse();
        assertThat(timeline.isRegistrationOpenAt(timeline.registrationCloseAt().minusNanos(1))).isTrue();
        assertThat(timeline.isRegistrationOpenAt(timeline.registrationCloseAt())).isFalse();
    }

    @Test
    void preferencesWindowIsFromFridayEveningToSaturday15() {
        assertThat(timeline.isPreferencesOpenAt(timeline.registrationCloseAt())).isTrue();
        assertThat(timeline.isPreferencesOpenAt(timeline.preferencesDeadline().minusNanos(1))).isTrue();
        assertThat(timeline.isPreferencesOpenAt(timeline.preferencesDeadline())).isFalse();
    }

    @Test
    void stagesChangeAtVersion2Boundaries() {
        assertThat(timeline.stageAt(timeline.registrationCloseAt().minusNanos(1))).isEqualTo(EventStage.REGISTRATION);
        assertThat(timeline.stageAt(timeline.registrationCloseAt())).isEqualTo(EventStage.PREFERENCES);
        assertThat(timeline.stageAt(timeline.preferencesDeadline())).isEqualTo(EventStage.CONFIRMATION);
        assertThat(timeline.stageAt(timeline.matchingDeadline())).isEqualTo(EventStage.LOCKED);
        assertThat(timeline.stageAt(timeline.endAt())).isEqualTo(EventStage.FINISHED);
    }

    @Test
    void containsActiveConditionOnly() {
        assertThat(timeline.contains(START)).isTrue();
        assertThat(timeline.contains(START.minusNanos(1))).isFalse();
        assertThat(timeline.contains(timeline.endAt())).isFalse();
    }

    @Test
    void stageCapabilitiesMatchVersion2() {
        assertThat(EventStage.REGISTRATION.allowsRegistration()).isTrue();
        assertThat(EventStage.PREFERENCES.allowsPreferences()).isTrue();
        assertThat(EventStage.CONFIRMATION.allowsConfirmations()).isTrue();
        assertThat(EventStage.LOCKED.allowsConfirmations()).isFalse();
        assertThat(EventStage.FINISHED.isFinished()).isTrue();
    }
}
