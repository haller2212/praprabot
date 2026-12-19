package seraphim.dev.praprabot.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.EventNotFoundException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.confirmation.ConfirmationService;
import seraphim.dev.praprabot.listing.ListService;
import seraphim.dev.praprabot.matching.PairingService;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.participant.DeletionService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Выполняет временные задачи одного условия в отдельной транзакции.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventLifecycleProcessor {

    private static final Duration LAST_ROUND_GRACE = Duration.ofMinutes(5);

    private final EventRepository events;
    private final EventStageExecutionRepository executions;
    private final PairingService pairingService;
    private final ConfirmationService confirmationService;
    private final NotificationService notificationService;
    private final ListService listService;
    private final DeletionService deletionService;
    private final Clock clock;

    @Transactional
    public void processEvent(long eventId) {
        Instant now = clock.instant();
        GameEvent event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));
        if (event.isCancelled()) {
            return;
        }
        EventTimeline timeline = event.timeline();
        deletionService.processDueDeletions(now);

        if (due(eventId, EventTask.REGISTRATION_OPENED, timeline, now)) {
            record(eventId, EventTask.REGISTRATION_OPENED, now);
        }
        if (due(eventId, EventTask.MISSES_PROCESSED, timeline, now)) {
            deletionService.processMisses(event, now);
            record(eventId, EventTask.MISSES_PROCESSED, now);
        }
        if (due(eventId, EventTask.LISTS_OPENED, timeline, now)) {
            listService.createVersion(event, "INITIAL");
            notificationService.personalLists(event);
            record(eventId, EventTask.LISTS_OPENED, now);
        }
        if (due(eventId, EventTask.FIRST_MATCHING, timeline, now)
                && now.isBefore(timeline.lastMatchingAt())) {
            pairingService.runScheduledMatching(eventId, EventTask.FIRST_MATCHING);
        }
        if (due(eventId, EventTask.SECOND_MATCHING, timeline, now)
                && now.isBefore(timeline.lastMatchingAt())) {
            pairingService.runScheduledMatching(eventId, EventTask.SECOND_MATCHING);
        }
        if (due(eventId, EventTask.REMINDER, timeline, now)) {
            notificationService.reminderWaiting(event);
            record(eventId, EventTask.REMINDER, now);
        }
        if (due(eventId, EventTask.LAST_MATCHING, timeline, now)
                && now.isBefore(timeline.lastMatchingAt().plus(LAST_ROUND_GRACE))) {
            pairingService.runScheduledMatching(eventId, EventTask.LAST_MATCHING);
        }
        if (due(eventId, EventTask.CONFIRMATION_CLOSED, timeline, now)) {
            confirmationService.closeConfirmationWindow(eventId);
        }
        if (due(eventId, EventTask.WEEK_REMINDER, timeline, now)) {
            notificationService.weekReminder(event);
            record(eventId, EventTask.WEEK_REMINDER, now);
        }
        if (due(eventId, EventTask.FEEDBACK, timeline, now)) {
            notificationService.feedback(event);
            record(eventId, EventTask.FEEDBACK, now);
        }
        if (due(eventId, EventTask.EVENT_FINISHED, timeline, now)) {
            if (event.getStatus() != EventStatus.FINISHED) {
                event.markFinished(now);
            }
            record(eventId, EventTask.EVENT_FINISHED, now);
        }
    }

    private boolean due(long eventId, EventTask task, EventTimeline timeline, Instant now) {
        return !executions.existsByEventIdAndStage(eventId, task) && task.isDue(timeline, now);
    }

    private void record(long eventId, EventTask task, Instant now) {
        executions.save(EventStageExecution.done(eventId, task, now));
        log.debug("Этап зафиксирован: eventId={}, task={}", eventId, task);
    }
}
