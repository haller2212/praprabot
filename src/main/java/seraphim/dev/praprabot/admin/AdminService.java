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
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminService {

    private final EventService eventService;
    private final EventRepository events;
    private final EventParticipantRepository participants;
    private final PairRepository pairs;
    private final ParticipantRepository participantRepository;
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
        return participants.findWithParticipantByEventIdAndStatusIn(
                        eventId, Arrays.asList(ParticipantStatus.values()))
                .stream()
                .map(registration -> {
                    Participant participant = registration.getParticipant();
                    return new AdminParticipant(
                            participant.getId(),
                            participant.fullName(),
                            registration.getStatus(),
                            participant.getWaitingPriority() > 0,
                            registration.getCreatedAt());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdminPair> pairs(long eventId) {
        List<Pair> eventPairs = pairs.findByEventIdOrderById(eventId);
        Set<Long> participantIds = eventPairs.stream()
                .flatMap(pair -> List.of(pair.getParticipant1Id(), pair.getParticipant2Id()).stream())
                .collect(Collectors.toSet());
        Map<Long, Participant> byId = participantRepository.findAllById(participantIds).stream()
                .collect(Collectors.toMap(Participant::getId, Function.identity()));

        return eventPairs.stream()
                .map(pair -> new AdminPair(
                        pair.getId(),
                        nameOf(byId, pair.getParticipant1Id()),
                        nameOf(byId, pair.getParticipant2Id()),
                        pair.getStatus(),
                        pair.getCreatedAt(),
                        pair.getDissolvedAt()))
                .toList();
    }

    @Transactional
    public GameEvent cancelCurrentEvent() {
        GameEvent event = eventService.findCurrentEvent()
                .or(() -> eventService.findRegistrationOpenEvent())
                .orElseThrow(EventNotActiveException::new);
        Instant now = clock.instant();
        event.cancel(now);

        for (Pair pair : pairs.findByEventIdAndStatusIn(
                event.getId(), List.of(PairStatus.PENDING, PairStatus.CONFIRMED))) {
            pair.dissolve(DissolutionReason.EVENT_CANCELLED, now);
        }
        notifications.eventCancelled(event);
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

    private static String nameOf(Map<Long, Participant> participants, long participantId) {
        Participant participant = participants.get(participantId);
        return participant != null ? participant.fullName() : "participant#" + participantId;
    }
}
