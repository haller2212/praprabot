package seraphim.dev.praprabot.common.time;

import java.time.Instant;

/**
 * Задачи планировщика, которые выполняются один раз на событие.
 */
public enum EventTask {

    REGISTRATION_OPENED,
    MISSES_PROCESSED,
    LISTS_OPENED,
    FIRST_MATCHING,
    SECOND_MATCHING,
    REMINDER,
    LAST_MATCHING,
    CONFIRMATION_CLOSED,
    WEEK_REMINDER,
    FEEDBACK,
    EVENT_FINISHED;

    public boolean isDue(EventTimeline timeline, Instant now) {
        return !now.isBefore(dueAt(timeline));
    }

    public Instant dueAt(EventTimeline timeline) {
        return switch (this) {
            case REGISTRATION_OPENED -> timeline.registrationOpenAt();
            case MISSES_PROCESSED -> timeline.startAt();
            case LISTS_OPENED -> timeline.registrationCloseAt();
            case FIRST_MATCHING -> timeline.firstMatchingAt();
            case SECOND_MATCHING -> timeline.secondMatchingAt();
            case REMINDER -> timeline.reminderAt();
            case LAST_MATCHING -> timeline.lastMatchingAt();
            case CONFIRMATION_CLOSED -> timeline.matchingDeadline();
            case WEEK_REMINDER -> timeline.weekReminderAt();
            case FEEDBACK -> timeline.feedbackAt();
            case EVENT_FINISHED -> timeline.endAt();
        };
    }
}
