package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.common.exception.EventNotActiveException;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionRepository;
import seraphim.dev.praprabot.user.User;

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
    private final PairConfirmationRepository confirmations;
    private final RegionRepository regions;
    private final NotificationService notifications;
    private final AuditService audit;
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

    @Transactional(readOnly = true)
    public List<Participant> searchParticipants(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase();
        return participantRepository.findByDeletedAtIsNullOrderByLastNameAscFirstNameAsc().stream()
                .filter(participant -> normalized.isEmpty()
                        || participant.fullName().toLowerCase().contains(normalized)
                        || (participant.getContact() != null
                        && participant.getContact().toLowerCase().contains(normalized)))
                .limit(20)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<AdminParticipantDetails> participantDetails(long participantId) {
        return participantRepository.findByIdAndDeletedAtIsNull(participantId)
                .map(participant -> new AdminParticipantDetails(
                        participant,
                        participant.getRegion() != null ? participant.getRegion().getName() : null,
                        participants.findByParticipantIdAndStatusIn(participantId,
                                List.of(ParticipantStatus.REGISTERED, ParticipantStatus.MATCHED,
                                        ParticipantStatus.CONFIRMED)).size()));
    }

    @Transactional
    public Participant updateContact(long participantId, String contact, User actor) {
        Participant participant = requireParticipant(participantId);
        String normalized = contact == null ? "" : contact.trim();
        if (normalized.isEmpty() || normalized.length() > 1000) {
            throw new DomainException("Контакт должен быть от 1 до 1000 символов.");
        }
        participant.setContact(normalized);
        participant.setUpdatedAt(clock.instant());
        Participant saved = participantRepository.save(participant);
        audit.log(actor.getId(), "PARTICIPANT_CONTACT_UPDATED", "PARTICIPANT", participantId, null);
        return saved;
    }

    @Transactional
    public Participant updateRegion(long participantId, long regionId, User actor) {
        Participant participant = requireParticipant(participantId);
        Region region = regions.findById(regionId)
                .orElseThrow(() -> new DomainException("Регион не найден."));
        participant.setRegion(region);
        participant.setUpdatedAt(clock.instant());
        Participant saved = participantRepository.save(participant);
        audit.log(actor.getId(), "PARTICIPANT_REGION_UPDATED", "PARTICIPANT", participantId,
                region.getName());
        return saved;
    }

    @Transactional
    public Participant updateCrossConsent(long participantId, boolean consent, User actor) {
        Participant participant = requireParticipant(participantId);
        participant.setCrossRegionConsent(consent);
        participant.setUpdatedAt(clock.instant());
        Participant saved = participantRepository.save(participant);
        audit.log(actor.getId(), "PARTICIPANT_CROSS_CONSENT_UPDATED", "PARTICIPANT", participantId,
                String.valueOf(consent));
        return saved;
    }

    @Transactional
    public Pair createManualPair(long firstId, long secondId, User actor) {
        if (firstId == secondId) {
            throw new DomainException("Нельзя объединить участника с самим собой.");
        }
        GameEvent event = eventService.findCurrentEvent()
                .or(() -> eventService.findRegistrationOpenEvent())
                .orElseThrow(EventNotActiveException::new);
        Instant now = clock.instant();
        EventParticipant first = participants.findByEventIdAndParticipantId(event.getId(), firstId)
                .filter(registration -> registration.getStatus() == ParticipantStatus.REGISTERED)
                .orElseThrow(() -> new DomainException("Первый участник не свободен в текущем условии."));
        EventParticipant second = participants.findByEventIdAndParticipantId(event.getId(), secondId)
                .filter(registration -> registration.getStatus() == ParticipantStatus.REGISTERED)
                .orElseThrow(() -> new DomainException("Второй участник не свободен в текущем условии."));
        if (pairs.findActiveForParticipant(event.getId(), firstId,
                List.of(PairStatus.PENDING, PairStatus.CONFIRMED)).isPresent()
                || pairs.findActiveForParticipant(event.getId(), secondId,
                List.of(PairStatus.PENDING, PairStatus.CONFIRMED)).isPresent()) {
            throw new DomainException("У одного из участников уже есть активная пара.");
        }
        Pair pair = pairs.save(Pair.pending(event.getId(), firstId, secondId, now));
        confirmations.save(PairConfirmation.pending(pair.getId(), firstId));
        confirmations.save(PairConfirmation.pending(pair.getId(), secondId));
        first.markMatched(now);
        second.markMatched(now);
        notifications.pairAssigned(pair, first.getParticipant(), second.getParticipant());
        audit.log(actor.getId(), "PAIR_CREATED_MANUALLY", "PAIR", pair.getId(),
                firstId + " - " + secondId);
        return pair;
    }

    @Transactional
    public Pair dissolvePair(long pairId, User actor) {
        Pair pair = pairs.findByIdForUpdate(pairId)
                .orElseThrow(() -> new DomainException("Пара не найдена."));
        if (!pair.isActive()) {
            throw new DomainException("Пара уже не активна.");
        }
        Instant now = clock.instant();
        pair.dissolve(DissolutionReason.ADMIN_CANCELLED, now);
        for (long participantId : List.of(pair.getParticipant1Id(), pair.getParticipant2Id())) {
            participants.findByEventIdAndParticipantId(pair.getEventId(), participantId)
                    .filter(registration -> registration.getStatus() == ParticipantStatus.MATCHED
                            || registration.getStatus() == ParticipantStatus.CONFIRMED)
                    .ifPresent(registration -> registration.free(now));
        }
        notifications.pairAdminCancelled(pair);
        audit.log(actor.getId(), "PAIR_DISSOLVED_MANUALLY", "PAIR", pair.getId(), null);
        return pair;
    }

    @Transactional
    public GameEvent setCrossRegion(long eventId, boolean enabled, User actor) {
        GameEvent event = events.findById(eventId)
                .orElseThrow(() -> new DomainException("Условие не найдено."));
        event.setCrossRegionEnabled(enabled);
        GameEvent saved = events.save(event);
        audit.log(actor.getId(), "EVENT_CROSS_REGION_UPDATED", "EVENT", eventId, String.valueOf(enabled));
        return saved;
    }

    @Transactional
    public void warnParticipant(long participantId, String text, User actor) {
        String normalized = text == null ? "" : text.trim();
        if (normalized.isEmpty()) {
            throw new DomainException("Текст предупреждения пуст.");
        }
        Participant participant = requireParticipant(participantId);
        notifications.warn(participant, normalized);
        audit.log(actor.getId(), "PARTICIPANT_WARNED", "PARTICIPANT", participantId, normalized);
    }

    private Participant requireParticipant(long participantId) {
        return participantRepository.findByIdAndDeletedAtIsNull(participantId)
                .orElseThrow(() -> new DomainException("Участник не найден."));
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
