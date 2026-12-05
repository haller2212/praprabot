package seraphim.dev.praprabot.matching;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.EventNotFoundException;
import seraphim.dev.praprabot.common.exception.MatchingNotAllowedException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventStageExecution;
import seraphim.dev.praprabot.event.EventStageExecutionRepository;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Применяет результат алгоритма подбора к БД: создаёт пары, записи подтверждений
 * и переводит участников в статус «ожидает подтверждения».
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PairingService {

    private static final List<PairStatus> ACTIVE_PAIR_STATUSES =
            List.of(PairStatus.PENDING, PairStatus.CONFIRMED);

    private final EventRepository events;
    private final EventParticipantRepository participants;
    private final PairRepository pairs;
    private final PairConfirmationRepository confirmations;
    private final EventStageExecutionRepository executions;
    private final MatchingService matchingService;
    private final NotificationService notificationService;
    private final GameProperties properties;
    private final Clock clock;

    /**
     * Первичный подбор: выполняется после окна предпочтений или досрочно, если
     * это разрешено конфигурацией и все участники сохранили предпочтения.
     * Идемпотентен: повторный вызов не создаёт новые пары.
     */
    @Transactional
    public PairingResult runPrimaryMatching(long eventId) {
        Instant now = clock.instant();
        GameEvent event = lockEvent(eventId);

        if (executions.existsByEventIdAndStage(eventId, EventTask.PREFERENCES_CLOSED)) {
            return existingResult(event);
        }

        List<Pair> alreadyCreated = pairs.findByEventIdAndStatusIn(eventId, ACTIVE_PAIR_STATUSES);
        if (!alreadyCreated.isEmpty()) {
            executions.save(EventStageExecution.done(eventId, EventTask.PREFERENCES_CLOSED, now));
            return new PairingResult(alreadyCreated, countUnmatched(event));
        }

        if (now.isBefore(event.getStartAt())) {
            throw new MatchingNotAllowedException("Событие ещё не началось");
        }
        if (!now.isBefore(event.timeline().matchingDeadline())) {
            throw new MatchingNotAllowedException("Окно подбора уже закрыто");
        }
        if (!canRun(event, now)) {
            throw new MatchingNotAllowedException("Ещё не все участники сохранили предпочтения");
        }

        MatchingResult result = matchingService.computeForEvent(event);
        List<Pair> created = persistPairs(event, result, now);
        executions.save(EventStageExecution.done(eventId, EventTask.PREFERENCES_CLOSED, now));

        log.info("Первичный подбор выполнен: eventId={}, pairs={}, unmatched={}",
                eventId, created.size(), result.unmatchedUserIds().size());
        return new PairingResult(created, result.unmatchedUserIds().size());
    }

    /**
     * Повторный подбор свободных участников. Вызывается внутри транзакции
     * отказа, когда строка события уже заблокирована.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Pair> rematchFreeParticipants(GameEvent event, Instant now) {
        if (!now.isBefore(event.timeline().matchingDeadline())) {
            return List.of();
        }
        MatchingResult result = matchingService.computeForEvent(event);
        List<Pair> created = persistPairs(event, result, now);
        if (!created.isEmpty()) {
            log.info("Повторный подбор: eventId={}, pairs={}", event.getId(), created.size());
        }
        return created;
    }

    /**
     * Проверка готовности к первичному подбору без изменения состояния.
     */
    public boolean canRunPrimaryMatching(GameEvent event) {
        Instant now = clock.instant();
        if (now.isBefore(event.getStartAt())) {
            return false;
        }
        if (!now.isBefore(event.timeline().matchingDeadline())) {
            return false;
        }
        return canRun(event, now);
    }

    private boolean canRun(GameEvent event, Instant now) {
        if (!now.isBefore(event.timeline().preferencesDeadline())) {
            return true;
        }
        if (!properties.isEarlyMatchingEnabled()) {
            return false;
        }
        List<EventParticipant> registered = participants.findByEventIdAndStatus(
                event.getId(), ParticipantStatus.REGISTERED);
        return !registered.isEmpty() && registered.stream().allMatch(EventParticipant::hasSubmittedPreferences);
    }

    private List<Pair> persistPairs(GameEvent event, MatchingResult result, Instant now) {
        if (result.pairs().isEmpty()) {
            return List.of();
        }
        Map<Long, EventParticipant> free = participants
                .findWithUserByEventIdAndStatusIn(event.getId(), List.of(ParticipantStatus.REGISTERED))
                .stream()
                .collect(Collectors.toMap(participant -> participant.getUser().getId(), Function.identity()));

        List<Pair> created = new ArrayList<>(result.pairs().size());
        for (MatchingEdge edge : result.pairs()) {
            EventParticipant first = free.get(edge.user1Id());
            EventParticipant second = free.get(edge.user2Id());
            if (first == null || second == null) {
                throw new IllegalStateException("Подбор вернул участника вне пула свободных");
            }

            Pair pair = pairs.save(Pair.pending(event.getId(), edge.user1Id(), edge.user2Id(), now));
            confirmations.save(PairConfirmation.pending(pair.getId(), edge.user1Id()));
            confirmations.save(PairConfirmation.pending(pair.getId(), edge.user2Id()));
            first.markMatched(now);
            second.markMatched(now);
            notificationService.pairAssigned(pair, first.getUser(), second.getUser());
            created.add(pair);
        }
        return created;
    }

    private PairingResult existingResult(GameEvent event) {
        List<Pair> active = pairs.findByEventIdAndStatusIn(event.getId(), ACTIVE_PAIR_STATUSES);
        return new PairingResult(active, countUnmatched(event));
    }

    private int countUnmatched(GameEvent event) {
        return (int) participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.REGISTERED);
    }

    private GameEvent lockEvent(long eventId) {
        return events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));
    }
}
