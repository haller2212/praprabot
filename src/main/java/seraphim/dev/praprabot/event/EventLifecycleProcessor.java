package seraphim.dev.praprabot.event;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.EventNotFoundException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.confirmation.ConfirmationService;
import seraphim.dev.praprabot.matching.PairingService;
import seraphim.dev.praprabot.notification.NotificationService;

import java.time.Clock;
import java.time.Instant;

/**
 * Выполняет временные задачи одного события в отдельной транзакции.
 * Все задачи идемпотентны и фиксируются в event_stage_executions.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventLifecycleProcessor {

    private final EventRepository events;
    private final EventStageExecutionRepository executions;
    private final PairingService pairingService;
    private final ConfirmationService confirmationService;
    private final NotificationService notificationService;
    private final Clock clock;

    @Transactional
    public void processEvent(long eventId) {
        Instant now = clock.instant();
        GameEvent event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));
        if (event.isCancelled()) {
            return;
        }

        if (!now.isBefore(event.getRegistrationOpenAt())
                && !executed(eventId, EventTask.REGISTRATION_OPENED)) {
            record(eventId, EventTask.REGISTRATION_OPENED, now);
        }

        if (!now.isBefore(event.getStartAt())
                && !executed(eventId, EventTask.EVENT_STARTED)) {
            if (now.isBefore(event.timeline().preferencesDeadline())) {
                notificationService.eventStarted(event);
            }
            record(eventId, EventTask.EVENT_STARTED, now);
        }

        if (!executed(eventId, EventTask.PREFERENCES_CLOSED)
                && now.isBefore(event.timeline().matchingDeadline())
                && pairingService.canRunPrimaryMatching(event)) {
            pairingService.runPrimaryMatching(eventId);
        }

        if (!now.isBefore(event.timeline().matchingDeadline())
                && !executed(eventId, EventTask.CONFIRMATION_CLOSED)) {
            confirmationService.closeConfirmationWindow(eventId);
        }

        if (!now.isBefore(event.getEndAt())) {
            if (event.getStatus() != EventStatus.FINISHED) {
                event.markFinished(now);
            }
            if (!executed(eventId, EventTask.EVENT_FINISHED)) {
                record(eventId, EventTask.EVENT_FINISHED, now);
            }
        }
    }

    private boolean executed(long eventId, EventTask task) {
        return executions.existsByEventIdAndStage(eventId, task);
    }

    private void record(long eventId, EventTask task, Instant now) {
        executions.save(EventStageExecution.done(eventId, task, now));
        log.debug("Этап зафиксирован: eventId={}, task={}", eventId, task);
    }
}
