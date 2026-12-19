package seraphim.dev.praprabot.registration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.exception.RegistrationClosedException;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;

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
    private final ParticipantRepository participantRepository;
    private final Clock clock;

    @Transactional
    public RegistrationResult register(Participant participant) {
        // регистрация на новое условие отменяет отложенное удаление
        requirePersisted(participant);
        Instant now = clock.instant();
        GameEvent event = eventService.findRegistrationOpenEvent()
                .orElseThrow(RegistrationClosedException::new);
        if (participant.hasDeletionRequest()) {
            Participant managed = participantRepository.findById(participant.getId()).orElse(participant);
            managed.cancelDeletionRequest(now);
            participantRepository.save(managed);
            participant = managed;
            log.info("Отложенное удаление отменено регистрацией: participantId={}", participant.getId());
        }

        Optional<EventParticipant> existing = participants.findByEventIdAndParticipantId(
                event.getId(), participant.getId());
        if (existing.isPresent()) {
            EventParticipant registration = existing.get();
            if (registration.getStatus() != ParticipantStatus.CANCELLED) {
                return new RegistrationResult(event, registration, false);
            }
            registration.reactivate(now);
            log.info("Регистрация восстановлена: eventId={}, participantId={}",
                    event.getId(), participant.getId());
            return new RegistrationResult(event, registration, true);
        }

        EventParticipant registration = participants.save(new EventParticipant(event, participant, now));
        log.info("Участник зарегистрирован: eventId={}, participantId={}",
                event.getId(), participant.getId());
        return new RegistrationResult(event, registration, true);
    }

    @Transactional
    public RegistrationResult cancel(Participant participant) {
        requirePersisted(participant);
        Instant now = clock.instant();
        GameEvent event = eventService.findRegistrationOpenEvent()
                .orElseThrow(RegistrationClosedException::new);

        EventParticipant registration = participants.findByEventIdAndParticipantId(
                        event.getId(), participant.getId())
                .orElseThrow(NotRegisteredException::new);

        if (registration.getStatus() == ParticipantStatus.CANCELLED) {
            return new RegistrationResult(event, registration, false);
        }
        if (registration.getStatus() != ParticipantStatus.REGISTERED) {
            throw new RegistrationClosedException();
        }

        registration.cancel(now);
        log.info("Регистрация отменена: eventId={}, participantId={}", event.getId(), participant.getId());
        return new RegistrationResult(event, registration, true);
    }

    @Transactional(readOnly = true)
    public Optional<EventParticipant> findParticipant(GameEvent event, Participant participant) {
        return participants.findByEventIdAndParticipantId(event.getId(), participant.getId());
    }

    @Transactional(readOnly = true)
    public boolean isRegistered(GameEvent event, Participant participant) {
        return findParticipant(event, participant).map(EventParticipant::isRegistered).orElse(false);
    }

    @Transactional(readOnly = true)
    public List<ParticipantView> listParticipants(GameEvent event) {
        return participants.findWithParticipantByEventIdAndStatusIn(event.getId(), ACTIVE_STATUSES).stream()
                .map(registration -> {
                    Participant participant = registration.getParticipant();
                    String username = participant.getTelegramAccount() != null
                            ? participant.getTelegramAccount().getUsername()
                            : null;
                    return new ParticipantView(participant.getId(), participant.shortName(), username);
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public long countRegistered(GameEvent event) {
        return participants.countByEventIdAndStatus(event.getId(), ParticipantStatus.REGISTERED);
    }

    private static void requirePersisted(Participant participant) {
        if (participant.getId() == null) {
            throw new IllegalStateException("Участник должен быть сохранён до регистрации");
        }
        if (participant.isDeleted()) {
            throw new IllegalStateException("Участник удалён");
        }
    }
}
