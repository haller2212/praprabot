package seraphim.dev.praprabot.confirmation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.exception.ConfirmedPairImmutableException;
import seraphim.dev.praprabot.common.exception.EventNotActiveException;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.listing.ListService;
import seraphim.dev.praprabot.notification.NotificationService;
import seraphim.dev.praprabot.pair.DissolutionReason;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Отказ от участия до субботы 15:00 (ТЗ v2.0 §8). Предложения с участием
 * отказавшегося отменяются, список пересматривается и рассылается заново.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class WithdrawalService {

    private final EventService events;
    private final EventParticipantRepository registrations;
    private final PairRepository pairs;
    private final NotificationService notifications;
    private final ListService lists;
    private final Clock clock;

    @Transactional
    public GameEvent withdraw(Participant participant) {
        Instant now = clock.instant();
        GameEvent event = events.findPreferencesEvent().orElseThrow(EventNotActiveException::new);
        EventParticipant registration = registrations.findByEventIdAndParticipantId(
                        event.getId(), participant.getId())
                .orElseThrow(NotRegisteredException::new);

        if (registration.getStatus() == ParticipantStatus.WITHDRAWN
                || registration.getStatus() == ParticipantStatus.CANCELLED) {
            return event;
        }
        if (registration.getStatus() == ParticipantStatus.CONFIRMED) {
            throw new ConfirmedPairImmutableException();
        }

        Pair active = pairs.findActiveForParticipant(event.getId(), participant.getId(),
                List.of(PairStatus.PENDING, PairStatus.CONFIRMED)).orElse(null);
        if (active != null) {
            if (active.isConfirmed()) {
                throw new ConfirmedPairImmutableException();
            }
            long partnerId = active.partnerOf(participant.getId());
            active.dissolve(DissolutionReason.WITHDRAWN, now);
            EventParticipant partner = registrations.findByEventIdAndParticipantId(event.getId(), partnerId)
                    .orElseThrow();
            partner.free(now);
            partner.addTemporaryPriority(now);
            notifications.pairDeclined(active, participant.getId());
        }
        registration.withdraw(now);

        lists.createVersion(event, "WITHDRAWAL");
        notifications.personalLists(event);
        log.info("Участник отказался от участия: eventId={}, participantId={}",
                event.getId(), participant.getId());
        return event;
    }
}
