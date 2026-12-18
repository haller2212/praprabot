package seraphim.dev.praprabot.listing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Персональные нумерованные списки участников. Номер однозначно соответствует
 * человеку в конкретной версии списка; при изменении состава создаётся новая
 * версия и нумерация пересчитывается.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ListService {

    private static final List<ParticipantStatus> LISTED_STATUSES = List.of(
            ParticipantStatus.REGISTERED,
            ParticipantStatus.MATCHED,
            ParticipantStatus.CONFIRMED);

    private final EventParticipantRepository registrations;
    private final EventListVersionRepository versions;
    private final EventListEntryRepository entries;
    private final Clock clock;

    /**
     * Создаёт новую версию списка. Для INITIAL повторный вызов возвращает
     * уже созданную версию (идемпотентность планировщика).
     */
    @Transactional
    public EventListVersion createVersion(GameEvent event, String reason) {
        Optional<EventListVersion> latest = versions.findTopByEventIdOrderByVersionDesc(event.getId());
        if ("INITIAL".equals(reason) && latest.isPresent()) {
            return latest.get();
        }
        List<Participant> participants = registrations
                .findWithParticipantByEventIdAndStatusIn(event.getId(), LISTED_STATUSES)
                .stream()
                .map(EventParticipant::getParticipant)
                .sorted(Comparator.comparing(Participant::fullName).thenComparing(Participant::getId))
                .toList();

        int versionNumber = latest.map(version -> version.getVersion() + 1).orElse(1);
        EventListVersion version = versions.save(new EventListVersion(
                event.getId(), versionNumber, reason, clock.instant()));
        for (Participant viewer : participants) {
            int number = 1;
            for (Participant target : participants) {
                if (!viewer.getId().equals(target.getId())) {
                    entries.save(new EventListEntry(version.getId(), viewer.getId(), target.getId(), number++));
                }
            }
        }
        log.info("Создана версия списка: eventId={}, version={}, reason={}, participants={}",
                event.getId(), versionNumber, reason, participants.size());
        return version;
    }

    @Transactional(readOnly = true)
    public Optional<EventListVersion> latest(Long eventId) {
        return versions.findTopByEventIdOrderByVersionDesc(eventId);
    }

    @Transactional(readOnly = true)
    public List<EventListEntry> entries(long listVersionId) {
        return entries.findByListVersionIdOrderByViewerParticipantIdAscNumberAsc(listVersionId);
    }
}
