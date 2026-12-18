package seraphim.dev.praprabot.matching;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.EventNotFoundException;
import seraphim.dev.praprabot.common.exception.MatchingNotAllowedException;
import seraphim.dev.praprabot.common.time.EventTask;
import seraphim.dev.praprabot.common.time.EventTimeline;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Плановые раунды подбора: суббота 15:00, суббота 20:00, воскресенье 11:00.
 * После 11:00 новые предложения не формируются.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PairingService {

    private static final List<PairStatus> ACTIVE_PAIR_STATUSES =
            List.of(PairStatus.PENDING, PairStatus.CONFIRMED);
    private static final Duration LAST_ROUND_GRACE = Duration.ofMinutes(5);

    private final EventRepository events;
    private final EventParticipantRepository participants;
    private final PairRepository pairs;
    private final PairConfirmationRepository confirmations;
    private final EventStageExecutionRepository executions;
    private final MatchingService matchingService;
    private final NotificationService notificationService;
    private final Clock clock;

    @Transactional
    public PairingResult runScheduledMatching(long eventId, EventTask task) {
        if (task != EventTask.FIRST_MATCHING
                && task != EventTask.SECOND_MATCHING
                && task != EventTask.LAST_MATCHING) {
            throw new IllegalArgumentException("Не раунд подбора: " + task);
        }
        Instant now = clock.instant();
        GameEvent event = lockEvent(eventId);
        EventTimeline timeline = event.timeline();

        if (executions.existsByEventIdAndStage(eventId, task)) {
            return existingResult(event);
        }
        if (now.isBefore(task.dueAt(timeline))) {
            throw new MatchingNotAllowedException("Раунд подбора ещё не наступил");
        }
        boolean allowed = switch (task) {
            case FIRST_MATCHING, SECOND_MATCHING -> now.isBefore(timeline.lastMatchingAt());
            case LAST_MATCHING -> now.isBefore(timeline.lastMatchingAt().plus(LAST_ROUND_GRACE));
            default -> false;
        };
        if (!allowed) {
            throw new MatchingNotAllowedException("Окно подбора уже закрыто");
        }

        MatchingResult result = matchingService.computeForEvent(event);
        List<Pair> created = persistPairs(event, result, now);
        executions.save(EventStageExecution.done(eventId, task, now));
        log.info("Раунд подбора {}: eventId={}, pairs={}, unmatched={}",
                task, eventId, created.size(), result.unmatchedUserIds().size());
        return new PairingResult(created, result.unmatchedUserIds().size());
    }

    private List<Pair> persistPairs(GameEvent event, MatchingResult result, Instant now) {
        if (result.pairs().isEmpty()) {
            return List.of();
        }
        Map<Long, EventParticipant> free = participants
                .findWithParticipantByEventIdAndStatusIn(event.getId(), List.of(ParticipantStatus.REGISTERED))
                .stream()
                .collect(Collectors.toMap(registration -> registration.getParticipant().getId(), Function.identity()));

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
            notificationService.pairAssigned(pair, first.getParticipant(), second.getParticipant());
            created.add(pair);
        }
        return created;
    }

    private PairingResult existingResult(GameEvent event) {
        List<Pair> active = pairs.findByEventIdAndStatusIn(event.getId(), ACTIVE_PAIR_STATUSES);
        int unmatched = (int) participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.REGISTERED);
        return new PairingResult(active, unmatched);
    }

    private GameEvent lockEvent(long eventId) {
        return events.findByIdForUpdate(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));
    }
}
