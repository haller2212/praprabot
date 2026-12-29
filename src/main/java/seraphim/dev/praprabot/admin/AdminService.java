package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.EventNotActiveException;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Чтение состояния событий и аварийные действия администратора.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminService {

    private static final List<ParticipantStatus> ACTIVE_PARTICIPANT_STATUSES = List.of(
            ParticipantStatus.REGISTERED,
            ParticipantStatus.MATCHED,
            ParticipantStatus.CONFIRMED,
            ParticipantStatus.WITHOUT_PAIR);

    private final EventService eventService;
    private final EventRepository events;
    private final EventParticipantRepository participants;
    private final PairRepository pairs;
    private final UserRepository users;
    private final NotificationService notifications;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Optional<AdminEventView> currentEvent() {
        return eventService.findCurrentEvent()
                .or(() -> eventService.findRegistrationOpenEvent())
                .map(this::toView);
    }

    @Transactional(readOnly = true)
    public List<AdminEventView> recentEvents(int limit) {
        return events.findTop10ByOrderByStartAtDesc().stream()
                .limit(limit)
                .map(this::toView)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdminParticipant> participants(long eventId) {
        return participants.findWithUserByEventIdAndStatusIn(
                        eventId, Arrays.asList(ParticipantStatus.values()))
                .stream()
                .map(participant -> new AdminParticipant(
                        participant.getUser().getId(),
                        participant.getUser().displayName(),
                        participant.getStatus(),
                        participant.isPriority(),
                        participant.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdminPair> pairs(long eventId) {
        List<Pair> eventPairs = pairs.findByEventIdOrderById(eventId);
        Set<Long> userIds = eventPairs.stream()
                .flatMap(pair -> List.of(pair.getUser1Id(), pair.getUser2Id()).stream())
                .collect(Collectors.toSet());
        Map<Long, User> byId = users.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        return eventPairs.stream()
                .map(pair -> new AdminPair(
                        pair.getId(),
                        nameOf(byId, pair.getUser1Id()),
                        nameOf(byId, pair.getUser2Id()),
                        pair.getStatus(),
                        pair.getCreatedAt(),
                        pair.getDissolvedAt()))
                .toList();
    }

    /**
     * Аварийная отмена события: уведомляет участников, распускает активные пары
     * и переводит всех участников в CANCELLED. История пар сохраняется.
     */
    @Transactional
    public GameEvent cancelCurrentEvent() {
        GameEvent candidate = eventService.findCurrentEvent()
                .or(() -> eventService.findRegistrationOpenEvent())
                .orElseThrow(EventNotActiveException::new);

        // Тот же порядок блокировок, что и в операциях подтверждения/отказа:
        // сначала строка события, затем связанные с ним данные.
        GameEvent event = events.findByIdForUpdate(candidate.getId())
                .orElseThrow(EventNotActiveException::new);
        if (event.isCancelled()) {
            throw new EventNotActiveException();
        }

        Instant now = clock.instant();

        // Уведомления формируются до смены статусов участников, поскольку
        // NotificationService выбирает получателей по активным статусам.
        notifications.eventCancelled(event);

        for (Pair pair : pairs.findByEventIdAndStatusIn(
                event.getId(), List.of(PairStatus.PENDING, PairStatus.CONFIRMED))) {
            pair.dissolve(DissolutionReason.EVENT_CANCELLED, now);
        }

        for (EventParticipant participant : participants.findByEventIdAndStatusIn(
                event.getId(), ACTIVE_PARTICIPANT_STATUSES)) {
            participant.cancel(now);
        }

        event.cancel(now);
        log.warn("Событие отменено администратором: eventId={}", event.getId());
        return event;
    }

    private AdminEventView toView(GameEvent event) {
        Instant now = clock.instant();
        return new AdminEventView(
                event,
                event.stageAt(now),
                participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.REGISTERED),
                participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.MATCHED),
                participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.CONFIRMED),
                participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.WITHOUT_PAIR),
                pairs.countByEventIdAndStatus(event.getId(), PairStatus.PENDING),
                pairs.countByEventIdAndStatus(event.getId(), PairStatus.CONFIRMED),
                pairs.countByEventIdAndStatus(event.getId(), PairStatus.DISSOLVED));
    }

    private static String nameOf(Map<Long, User> users, long userId) {
        User user = users.get(userId);
        return user != null ? user.displayName() : "user#" + userId;
    }
}
