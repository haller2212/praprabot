package seraphim.dev.praprabot.participant;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.audit.AuditService;
import seraphim.dev.praprabot.common.exception.DomainException;
import seraphim.dev.praprabot.event.EventRepository;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.listing.ListService;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.preference.PreferenceRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Правила удаления данных (ТЗ v2.0 §14): три пропуска подряд, самостоятельное
 * удаление, отложенное удаление после условия с подтверждённой парой.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DeletionService {

    private final ParticipantRepository participants;
    private final EventParticipantRepository registrations;
    private final EventService events;
    private final EventRepository eventRepository;
    private final PairRepository pairs;
    private final NotificationService notifications;
    private final ListService lists;
    private final PreferenceRepository preferences;
    private final AuditService audit;
    private final Clock clock;

    /**
     * Запрос пользователя удалить данные участника. При подтверждённой паре
     * удаление откладывается до окончания текущего условия.
     */
    @Transactional
    public DeletionOutcome requestSelfDeletion(Participant participant, User actor) {
        Participant managed = requireParticipant(participant.getId());
        Instant now = clock.instant();
        GameEvent current = events.findCurrentEvent().orElse(null);
        if (current != null && pairs.findActiveForParticipant(current.getId(), managed.getId(),
                List.of(PairStatus.CONFIRMED)).isPresent()) {
            managed.requestDeletion(now, current.getEndAt());
            participants.save(managed);
            audit.log(actor.getId(), "DELETION_DEFERRED", "PARTICIPANT", managed.getId(),
                    "due=" + current.getEndAt());
            return new DeletionOutcome(true, current.getEndAt());
        }
        deleteNow(managed, actor.getId(), "SELF", now);
        return new DeletionOutcome(false, null);
    }

    /**
     * Обрабатывает пропуски при старте условия: участие обнуляет счётчик,
     * отсутствие заявки увеличивает его; после трёх пропусков данные удаляются.
     */
    @Transactional
    public void processMisses(GameEvent event, Instant now) {
        List<Participant> all = participants.findByDeletedAtIsNullOrderByLastNameAscFirstNameAsc();
        for (Participant participant : all) {
            if (participant.hasDeletionRequest()
                    || participant.getCreatedAt() == null
                    || !participant.getCreatedAt().isBefore(event.getStartAt())) {
                continue;
            }
            if (registrations.findByEventIdAndParticipantId(event.getId(), participant.getId()).isPresent()) {
                if (participant.getMissedConditions() > 0) {
                    participant.resetMissedConditions(now);
                    participants.save(participant);
                }
                continue;
            }
            participant.increaseMissedConditions(now);
            if (participant.getMissedConditions() >= 3) {
                deleteNow(participant, null, "MISSED_THREE_CONDITIONS", now);
            } else {
                participants.save(participant);
            }
        }
    }

    @Transactional
    public void processDueDeletions(Instant now) {
        for (Participant participant : participants
                .findByDeletionDueAtLessThanEqualAndDeletedAtIsNull(now)) {
            deleteNow(participant, null, "DEFERRED", now);
        }
    }

    private void deleteNow(Participant participant, Long actorUserId, String reason, Instant now) {
        if (participant.isDeleted()) {
            return;
        }
        GameEvent current = events.findCurrentEvent().orElse(null);
        if (current != null) {
            pairs.findActiveForParticipant(current.getId(), participant.getId(),
                    List.of(PairStatus.PENDING)).ifPresent(pair -> dissolvePending(pair, participant, now));
        }

        List<EventParticipant> active = registrations.findByParticipantIdAndStatusIn(participant.getId(),
                List.of(ParticipantStatus.REGISTERED, ParticipantStatus.MATCHED, ParticipantStatus.CONFIRMED));
        for (EventParticipant registration : active) {
            GameEvent event = eventRepository.findById(registration.getEvent().getId()).orElse(null);
            if (event == null || !event.getEndAt().isAfter(now)) {
                continue;
            }
            registration.withdraw(now);
            if (lists.latest(event.getId()).isPresent()) {
                lists.createVersion(event, "DELETION");
                notifications.personalLists(event);
            }
        }

        preferences.deleteAllInvolving(participant.getId());
        participant.anonymize(now);
        participants.save(participant);
        audit.log(actorUserId, "PARTICIPANT_DELETED", "PARTICIPANT", participant.getId(), reason);
        log.info("Данные участника удалены: participantId={}, reason={}", participant.getId(), reason);
    }

    private void dissolvePending(Pair pair, Participant participant, Instant now) {
        long partnerId = pair.partnerOf(participant.getId());
        pair.dissolve(DissolutionReason.DELETED, now);
        registrations.findByEventIdAndParticipantId(pair.getEventId(), partnerId)
                .ifPresent(partner -> {
                    partner.free(now);
                    partner.addTemporaryPriority(now);
                });
        notifications.pairDeclined(pair, participant.getId());
    }

    private Participant requireParticipant(long participantId) {
        return participants.findByIdAndDeletedAtIsNull(participantId)
                .orElseThrow(() -> new DomainException("Участник не найден."));
    }
}
