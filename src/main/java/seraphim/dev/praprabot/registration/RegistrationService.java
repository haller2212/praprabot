package seraphim.dev.praprabot.registration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.exception.RegistrationClosedException;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class RegistrationService {

    private static final List<ParticipantStatus> ACTIVE_STATUSES = List.of(
            ParticipantStatus.REGISTERED,
            ParticipantStatus.MATCHED,
            ParticipantStatus.CONFIRMED);

    private final EventService eventService;
    private final EventParticipantRepository participants;
    private final Clock clock;

    /**
     * Регистрирует пользователя на открытое событие. Повторный вызов идемпотентен.
     */
    @Transactional
    public RegistrationResult register(User user) {
        requirePersisted(user);
        Instant now = clock.instant();
        GameEvent event = eventService.findRegistrationOpenEvent()
                .orElseThrow(RegistrationClosedException::new);

        Optional<EventParticipant> existing = participants.findByEventIdAndUserId(event.getId(), user.getId());
        if (existing.isPresent()) {
            EventParticipant participant = existing.get();
            if (participant.getStatus() != ParticipantStatus.CANCELLED) {
                return new RegistrationResult(event, participant, false);
            }
            participant.reactivate(now);
            log.info("Регистрация восстановлена: eventId={}, userId={}", event.getId(), user.getId());
            return new RegistrationResult(event, participant, true);
        }

        PrioritySource prioritySource = resolvePriority(user, event);
        EventParticipant participant = participants.save(
                new EventParticipant(event, user, prioritySource, now));
        log.info("Участник зарегистрирован: eventId={}, userId={}, priority={}",
                event.getId(), user.getId(), participant.isPriority());
        return new RegistrationResult(event, participant, true);
    }

    /**
     * Отменяет регистрацию, пока она открыта. Повторный вызов идемпотентен.
     */
    @Transactional
    public RegistrationResult cancel(User user) {
        requirePersisted(user);
        Instant now = clock.instant();
        GameEvent event = eventService.findRegistrationOpenEvent()
                .orElseThrow(RegistrationClosedException::new);

        EventParticipant participant = participants.findByEventIdAndUserId(event.getId(), user.getId())
                .orElseThrow(NotRegisteredException::new);

        if (participant.getStatus() == ParticipantStatus.CANCELLED) {
            return new RegistrationResult(event, participant, false);
        }
        if (participant.getStatus() != ParticipantStatus.REGISTERED) {
            throw new RegistrationClosedException();
        }

        participant.cancel(now);
        log.info("Регистрация отменена: eventId={}, userId={}", event.getId(), user.getId());
        return new RegistrationResult(event, participant, true);
    }

    @Transactional(readOnly = true)
    public Optional<EventParticipant> findParticipant(GameEvent event, User user) {
        return participants.findByEventIdAndUserId(event.getId(), user.getId());
    }

    @Transactional(readOnly = true)
    public boolean isRegistered(GameEvent event, User user) {
        return findParticipant(event, user)
                .map(EventParticipant::isRegistered)
                .orElse(false);
    }

    /**
     * Участники, которых можно показывать другим: зарегистрированные, в паре или
     * с подтверждённой парой. Отменённые и оставшиеся без пары не входят.
     */
    @Transactional(readOnly = true)
    public List<ParticipantView> listParticipants(GameEvent event) {
        return participants.findWithUserByEventIdAndStatusIn(event.getId(), ACTIVE_STATUSES).stream()
                .map(participant -> {
                    User user = participant.getUser();
                    return new ParticipantView(user.getId(), user.displayName(), user.getUsername());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public long countRegistered(GameEvent event) {
        return participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.REGISTERED);
    }

    /**
     * Приоритет резервного участника переносится только на непосредственно
     * следующее событие и только при самостоятельной регистрации.
     */
    private PrioritySource resolvePriority(User user, GameEvent event) {
        return eventService.findPreviousEvent(event)
                .flatMap(previous -> participants.findByEventIdAndUserId(previous.getId(), user.getId()))
                .filter(previous -> previous.isPriority()
                        && previous.getStatus() == ParticipantStatus.WITHOUT_PAIR)
                .map(previous -> PrioritySource.WITHOUT_PAIR_AT_DEADLINE)
                .orElse(null);
    }

    private static void requirePersisted(User user) {
        if (user.getId() == null) {
            throw new IllegalStateException("Пользователь должен быть сохранён до регистрации");
        }
    }
}
