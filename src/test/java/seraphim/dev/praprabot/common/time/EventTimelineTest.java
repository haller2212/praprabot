package seraphim.dev.praprabot.common.time;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class EventTimelineTest {

    private static final Instant START = Instant.parse("2026-12-10T18:00:00Z");
    private final EventTimeline timeline = EventTimeline.startingAt(START);

    @Test
    void computesAllBoundariesFromStart() {
        assertThat(timeline.endAt()).isEqualTo(START.plus(Duration.ofDays(14)));
        assertThat(timeline.registrationOpenAt()).isEqualTo(START.minus(Duration.ofHours(72)));
        assertThat(timeline.preferencesDeadline()).isEqualTo(START.plus(Duration.ofHours(24)));
        assertThat(timeline.matchingDeadline()).isEqualTo(START.plus(Duration.ofHours(48)));
    }

    @Test
    void registrationIsOpenThreeDaysBeforeStartAndClosesExactlyAtStart() {
        assertThat(timeline.isRegistrationOpenAt(START.minus(Duration.ofHours(72)))).isTrue();
        assertThat(timeline.isRegistrationOpenAt(START.minusSeconds(1))).isTrue();
        assertThat(timeline.isRegistrationOpenAt(START)).isFalse();
        assertThat(timeline.isRegistrationOpenAt(START.minus(Duration.ofHours(73)))).isFalse();
    }

    @Test
    void stageBeforeStartIsRegistration() {
        assertThat(timeline.stageAt(START.minus(Duration.ofDays(10)))).isEqualTo(EventStage.REGISTRATION);
        assertThat(timeline.stageAt(START.minusNanos(1))).isEqualTo(EventStage.REGISTRATION);
    }

    @Test
    void preferencesWindowIsFirst24Hours() {
        assertThat(timeline.stageAt(START)).isEqualTo(EventStage.PREFERENCES);
        assertThat(timeline.stageAt(START.plus(Duration.ofHours(24)).minusNanos(1)))
                .isEqualTo(EventStage.PREFERENCES);
        assertThat(timeline.stageAt(START.plus(Duration.ofHours(24))))
                .isEqualTo(EventStage.CONFIRMATION);
    }

    @Test
    void matchingClosesExactlyAt48Hours() {
        assertThat(timeline.stageAt(timeline.matchingDeadline().minusNanos(1)))
                .isEqualTo(EventStage.CONFIRMATION);
        assertThat(timeline.stageAt(timeline.matchingDeadline())).isEqualTo(EventStage.LOCKED);
        assertThat(timeline.stageAt(timeline.endAt().minusNanos(1))).isEqualTo(EventStage.LOCKED);
        assertThat(timeline.stageAt(timeline.endAt())).isEqualTo(EventStage.FINISHED);
    }

    @Test
    void containsUsesHalfOpenInterval() {
        assertThat(timeline.contains(START)).isTrue();
        assertThat(timeline.contains(START.minusNanos(1))).isFalse();
        assertThat(timeline.contains(timeline.endAt())).isFalse();
    }

    @Test
    void stageCapabilitiesMatchDefinition() {
        assertThat(EventStage.REGISTRATION.allowsRegistration()).isTrue();
        assertThat(EventStage.PREFERENCES.allowsPreferences()).isTrue();
        assertThat(EventStage.CONFIRMATION.allowsPreferences()).isFalse();
        assertThat(EventStage.CONFIRMATION.allowsConfirmations()).isTrue();
        assertThat(EventStage.LOCKED.allowsPairSelection()).isFalse();
        assertThat(EventStage.FINISHED.isFinished()).isTrue();
    }
}
