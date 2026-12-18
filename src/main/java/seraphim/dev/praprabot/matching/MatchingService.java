package seraphim.dev.praprabot.matching;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.preference.Preference;
import seraphim.dev.praprabot.preference.PreferenceRepository;
import seraphim.dev.praprabot.preference.PreferenceValue;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Загружает данные события и передаёт их в чистый алгоритм подбора.
 */
@Service
@RequiredArgsConstructor
public class MatchingService {

    private final EventParticipantRepository participants;
    private final PreferenceRepository preferences;
    private final MatchingSolver solver;

    @Transactional(readOnly = true)
    public MatchingResult computeForEvent(GameEvent event) {
        List<EventParticipant> registered = participants.findWithParticipantByEventIdAndStatusIn(
                event.getId(), List.of(ParticipantStatus.REGISTERED));
        Set<Long> participantIds = new HashSet<>();
        List<MatchingParticipant> matchingParticipants = registered.stream()
                .map(registration -> {
                    long participantId = registration.getParticipant().getId();
                    participantIds.add(participantId);
                    boolean priority = registration.getParticipant().getWaitingPriority() > 0
                            || registration.getTemporaryPriority() > 0;
                    return new MatchingParticipant(participantId, priority);
                })
                .toList();

        Set<DirectedPreference> positive = new HashSet<>();
        Set<DirectedPreference> negative = new HashSet<>();
        for (Preference preference : preferences.findByEventId(event.getId())) {
            if (!participantIds.contains(preference.getParticipantId())
                    || !participantIds.contains(preference.getTargetParticipantId())) {
                continue;
            }
            DirectedPreference directed = new DirectedPreference(
                    preference.getParticipantId(), preference.getTargetParticipantId());
            if (preference.getValue() == PreferenceValue.POSITIVE) {
                positive.add(directed);
            } else {
                negative.add(directed);
            }
        }

        Set<MatchingEdge> forbidden = Set.of();
        return solver.solve(new MatchingProblem(matchingParticipants, positive, negative, forbidden));
    }
}
