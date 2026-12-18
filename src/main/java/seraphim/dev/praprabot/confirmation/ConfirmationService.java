package seraphim.dev.praprabot.confirmation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.ConfirmationClosedException;
import seraphim.dev.praprabot.common.exception.ConfirmedPairImmutableException;
import seraphim.dev.praprabot.common.exception.EventNotFoundException;
import seraphim.dev.praprabot.common.exception.PairAccessDeniedException;
import seraphim.dev.praprabot.common.exception.PairNotActiveException;
import seraphim.dev.praprabot.common.exception.PairNotFoundException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStageExecution;
import seraphim.dev.praprabot.event.EventStageExecutionRepository;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.ConfirmationStatus;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class ConfirmationService {

    private final EventRepository events;
    private final EventParticipantRepository participants;
    private final PairRepository pairs;
    private final PairConfirmationRepository confirmations;
    private final NotificationService notificationService;
    private final EventStageExecutionRepository executions;
    private final Clock clock;

    @Transactional
    public ConfirmationOutcome confirm(long participantId, long pairId) {
        Instant now = clock.instant();
        LockedPair locked = lockPair(pairId);
        Pair pair = locked.pair();
        GameEvent event = locked.event();

        if (!pair.involves(participantId)) {
            throw new PairAccessDeniedException();
        }
        if (pair.getStatus() == PairStatus.DISSOLVED) {
            throw new PairNotActiveException();
        }
        if (pair.isConfirmed()) {
            return new ConfirmationOutcome(pair, event, true, List.of());
        }

        ensureWindowOpen(event, now);

        PairConfirmation mine = confirmationFor(pair.getId(), participantId);
        if (!mine.isAccepted()) {
            mine.accept(now);
            if (allAccepted(pair.getId())) {
                pair.confirm(now);
                markParticipantsConfirmed(event.getId(), pair, now);
                notificationService.pairConfirmed(pair);
                log.info("Пара подтверждена обоими участниками: eventId={}, pairId={}",
                        event.getId(), pair.getId());
            }
        }
        return new ConfirmationOutcome(pair, event, pair.isConfirmed(), List.of());
    }

    @Transactional
    public ConfirmationOutcome decline(long participantId, long pairId) {
        Instant now = clock.instant();
        LockedPair locked = lockPair(pairId);
        Pair pair = locked.pair();
        GameEvent event = locked.event();

        if (!pair.involves(participantId)) {
            throw new PairAccessDeniedException();
        }

        PairConfirmation mine = confirmationFor(pair.getId(), participantId);
        if (pair.getStatus() == PairStatus.DISSOLVED) {
            if (mine.getStatus() == ConfirmationStatus.DECLINED) {
                return new ConfirmationOutcome(pair, event, false, List.of());
            }
            throw new PairNotActiveException();
        }
        if (pair.isConfirmed()) {
            throw new ConfirmedPairImmutableException();
        }

        ensureWindowOpen(event, now);

        long rejectedId = pair.partnerOf(participantId);
        mine.decline(now);
        pair.dissolve(DissolutionReason.DECLINED, now);
        freeParticipants(event.getId(), pair, now);
        participant(event.getId(), rejectedId).addTemporaryPriority(now);

        // Новые предложения формируются только в плановые раунды подбора (ТЗ v2.0).
        notificationService.pairDeclined(pair, participantId);
        log.info("Пара распущена по отказу: eventId={}, pairId={}", event.getId(), pair.getId());
        return new ConfirmationOutcome(pair, event, false, List.of());
    }

    /**
     * Закрытие окна подтверждений: неподтверждённые пары распускаются,
     * оставшиеся без пары получают приоритет ожидания, подтверждённые
     * участники сбрасывают приоритет.
     */
    @Transactional
    public ConfirmationWindowResult closeConfirmationWindow(long eventId) {
        Instant now = clock.instant();
        GameEvent event = events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));

        if (executions.existsByEventIdAndStage(eventId, EventTask.CONFIRMATION_CLOSED)) {
            return new ConfirmationWindowResult(0, 0);
        }
        if (now.isBefore(event.timeline().matchingDeadline())) {
            throw new ConfirmationClosedException("Дедлайн подтверждений ещё не наступил");
        }

        int dissolvedPairs = 0;
        int withoutPair = 0;
        for (Pair pair : pairs.findByEventIdAndStatusIn(eventId, List.of(PairStatus.PENDING))) {
            pair.dissolve(DissolutionReason.TIMEOUT, now);
            for (long participantId : List.of(pair.getParticipant1Id(), pair.getParticipant2Id())) {
                EventParticipant registration = participant(eventId, participantId);
                registration.markWithoutPair(now);
                registration.getParticipant().increaseWaitingPriority(now);
                withoutPair++;
            }
            dissolvedPairs++;
        }

        for (EventParticipant registration : participants.findByEventIdAndStatus(
                eventId, ParticipantStatus.REGISTERED)) {
            registration.markWithoutPair(now);
            registration.getParticipant().increaseWaitingPriority(now);
            withoutPair++;
        }

        for (Pair pair : pairs.findByEventIdAndStatusIn(eventId, List.of(PairStatus.CONFIRMED))) {
            participant(eventId, pair.getParticipant1Id()).getParticipant().resetWaitingPriority(now);
            participant(eventId, pair.getParticipant2Id()).getParticipant().resetWaitingPriority(now);
        }

        for (EventParticipant registration : participants.findByEventIdAndStatusIn(
                eventId, List.of(ParticipantStatus.REGISTERED, ParticipantStatus.MATCHED,
                        ParticipantStatus.CONFIRMED, ParticipantStatus.WITHOUT_PAIR))) {
            registration.getParticipant().resetMissedConditions(now);
        }

        executions.save(EventStageExecution.done(eventId, EventTask.CONFIRMATION_CLOSED, now));
        log.info("Окно подтверждений закрыто: eventId={}, dissolvedPairs={}, withoutPair={}",
                eventId, dissolvedPairs, withoutPair);
        return new ConfirmationWindowResult(dissolvedPairs, withoutPair);
    }

    private void ensureWindowOpen(GameEvent event, Instant now) {
        if (event.getStatus() == EventStatus.CANCELLED) {
            throw new ConfirmationClosedException();
        }
        if (!now.isBefore(event.timeline().matchingDeadline())) {
            throw new ConfirmationClosedException();
        }
    }

    private PairConfirmation confirmationFor(long pairId, long participantId) {
        return confirmations.findByPairIdAndParticipantId(pairId, participantId)
                .orElseGet(() -> confirmations.save(PairConfirmation.pending(pairId, participantId)));
    }

    private boolean allAccepted(long pairId) {
        List<PairConfirmation> all = confirmations.findByPairId(pairId);
        return all.size() == 2 && all.stream().allMatch(PairConfirmation::isAccepted);
    }

    private void markParticipantsConfirmed(long eventId, Pair pair, Instant now) {
        participant(eventId, pair.getParticipant1Id()).markConfirmed(now);
        participant(eventId, pair.getParticipant2Id()).markConfirmed(now);
    }

    private void freeParticipants(long eventId, Pair pair, Instant now) {
        participant(eventId, pair.getParticipant1Id()).free(now);
        participant(eventId, pair.getParticipant2Id()).free(now);
    }

    private EventParticipant participant(long eventId, long participantId) {
        return participants.findByEventIdAndParticipantId(eventId, participantId)
                .orElseThrow(() -> new IllegalStateException(
                        "Участник " + participantId + " отсутствует в событии " + eventId));
    }

    private LockedPair lockPair(long pairId) {
        Pair snapshot = pairs.findById(pairId)
                .orElseThrow(() -> new PairNotFoundException(pairId));
        GameEvent event = events.findByIdForUpdate(snapshot.getEventId())
                .orElseThrow(() -> new EventNotFoundException(snapshot.getEventId()));
        Pair pair = pairs.findByIdForUpdate(pairId)
                .orElseThrow(() -> new PairNotFoundException(pairId));
        return new LockedPair(pair, event);
    }

    private record LockedPair(Pair pair, GameEvent event) {
    }
}
