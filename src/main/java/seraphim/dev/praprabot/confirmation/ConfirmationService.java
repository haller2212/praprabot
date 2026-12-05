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
import seraphim.dev.praprabot.matching.PairingService;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.ConfirmationStatus;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairRestriction;
import seraphim.dev.praprabot.pair.PairRestrictionRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.pair.RestrictionReason;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Подтверждение и отказ от пары, роспуск пар и закрытие окна подтверждений.
 *
 * <p>Все операции, меняющие пару, блокируют строку события, затем строку пары.
 * Единый порядок блокировок исключает взаимные блокировки и двойные назначения.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ConfirmationService {

    private final EventRepository events;
    private final EventParticipantRepository participants;
    private final PairRepository pairs;
    private final PairConfirmationRepository confirmations;
    private final PairRestrictionRepository restrictions;
    private final PairingService pairingService;
    private final NotificationService notificationService;
    private final EventStageExecutionRepository executions;
    private final Clock clock;

    /**
     * Подтверждение пары участником. Пара становится подтверждённой только после
     * согласия обоих; повторный вызов идемпотентен.
     */
    @Transactional
    public ConfirmationOutcome confirm(long userId, long pairId) {
        Instant now = clock.instant();
        LockedPair locked = lockPair(pairId);
        Pair pair = locked.pair();
        GameEvent event = locked.event();

        if (!pair.involves(userId)) {
            throw new PairAccessDeniedException();
        }
        if (pair.getStatus() == PairStatus.DISSOLVED) {
            throw new PairNotActiveException();
        }
        if (pair.isConfirmed()) {
            return new ConfirmationOutcome(pair, event, true, List.of());
        }

        ensureWindowOpen(event, now);

        PairConfirmation mine = confirmationFor(pair.getId(), userId);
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

    /**
     * Отказ от пары. Пара распускается немедленно, между участниками создаётся
     * взаимный жёсткий запрет, оба возвращаются в пул свободных и участвуют в
     * повторном подборе до дедлайна.
     */
    @Transactional
    public ConfirmationOutcome decline(long userId, long pairId) {
        Instant now = clock.instant();
        LockedPair locked = lockPair(pairId);
        Pair pair = locked.pair();
        GameEvent event = locked.event();

        if (!pair.involves(userId)) {
            throw new PairAccessDeniedException();
        }

        PairConfirmation mine = confirmationFor(pair.getId(), userId);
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

        mine.decline(now);
        pair.dissolve(DissolutionReason.DECLINED, now);
        ensureRestriction(event.getId(), pair, RestrictionReason.DECLINED, now);
        freeParticipants(event.getId(), pair, now);

        List<Pair> rematched = pairingService.rematchFreeParticipants(event, now);
        notificationService.pairDeclined(pair, userId);
        log.info("Пара распущена по отказу: eventId={}, pairId={}, rematched={}",
                event.getId(), pair.getId(), rematched.size());
        return new ConfirmationOutcome(pair, event, false, rematched);
    }

    /**
     * Момент start_at + 48 часов: неподтверждённые пары распускаются, все
     * оставшиеся без подтверждённой пары получают приоритет на следующее событие.
     * Идемпотентно.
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
            ensureRestriction(eventId, pair, RestrictionReason.TIMEOUT, now);
            for (long userId : List.of(pair.getUser1Id(), pair.getUser2Id())) {
                participant(eventId, userId).markWithoutPair(now);
                withoutPair++;
            }
            dissolvedPairs++;
        }

        for (EventParticipant participant : participants.findByEventIdAndStatus(
                eventId, ParticipantStatus.REGISTERED)) {
            participant.markWithoutPair(now);
            withoutPair++;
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

    private PairConfirmation confirmationFor(long pairId, long userId) {
        return confirmations.findByPairIdAndUserId(pairId, userId)
                .orElseGet(() -> confirmations.save(PairConfirmation.pending(pairId, userId)));
    }

    private boolean allAccepted(long pairId) {
        List<PairConfirmation> all = confirmations.findByPairId(pairId);
        return all.size() == 2 && all.stream().allMatch(PairConfirmation::isAccepted);
    }

    private void markParticipantsConfirmed(long eventId, Pair pair, Instant now) {
        participant(eventId, pair.getUser1Id()).markConfirmed(now);
        participant(eventId, pair.getUser2Id()).markConfirmed(now);
    }

    private void freeParticipants(long eventId, Pair pair, Instant now) {
        participant(eventId, pair.getUser1Id()).free(now);
        participant(eventId, pair.getUser2Id()).free(now);
    }

    private EventParticipant participant(long eventId, long userId) {
        return participants.findByEventIdAndUserId(eventId, userId)
                .orElseThrow(() -> new IllegalStateException(
                        "Участник " + userId + " отсутствует в событии " + eventId));
    }

    private void ensureRestriction(long eventId, Pair pair, RestrictionReason reason, Instant now) {
        long low = Math.min(pair.getUser1Id(), pair.getUser2Id());
        long high = Math.max(pair.getUser1Id(), pair.getUser2Id());
        if (!restrictions.existsByEventIdAndUserLowIdAndUserHighId(eventId, low, high)) {
            restrictions.save(PairRestriction.between(eventId, low, high, reason, now));
        }
    }

    /**
     * Блокировка события и пары в едином порядке: сначала событие, затем пара.
     */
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
