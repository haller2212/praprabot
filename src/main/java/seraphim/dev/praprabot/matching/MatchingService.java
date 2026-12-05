package seraphim.dev.praprabot.matching;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.pair.PairRestriction;
import seraphim.dev.praprabot.pair.PairRestrictionRepository;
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
 * Никаких решений о сохранении пар здесь не принимается — это задача
 * сервиса подтверждений (этап M5).
 */
@Service
@RequiredArgsConstructor
public class MatchingService {

    private final EventParticipantRepository participants;
    private final PreferenceRepository preferences;
    private final PairRestrictionRepository restrictions;
    private final MatchingSolver solver;

    @Transactional(readOnly = true)
    public MatchingResult computeForEvent(GameEvent event) {
        List<EventParticipant> registered = participants.findByEventIdAndStatus(
                event.getId(), ParticipantStatus.REGISTERED);
        Set<Long> participantIds = new HashSet<>();
        List<MatchingParticipant> matchingParticipants = registered.stream()
                .map(participant -> {
                    participantIds.add(participant.getUser().getId());
                    return new MatchingParticipant(participant.getUser().getId(), participant.isPriority());
                })
                .toList();

        Set<DirectedPreference> positive = new HashSet<>();
        Set<DirectedPreference> negative = new HashSet<>();
        for (Preference preference : preferences.findByEventId(event.getId())) {
            if (!participantIds.contains(preference.getUserId())
                    || !participantIds.contains(preference.getTargetUserId())) {
                continue;
            }
            DirectedPreference directed = new DirectedPreference(
                    preference.getUserId(), preference.getTargetUserId());
            if (preference.getValue() == PreferenceValue.POSITIVE) {
                positive.add(directed);
            } else {
                negative.add(directed);
            }
        }

        Set<MatchingEdge> forbidden = new HashSet<>();
        for (PairRestriction restriction : restrictions.findByEventId(event.getId())) {
            if (participantIds.contains(restriction.getUserLowId())
                    && participantIds.contains(restriction.getUserHighId())) {
                forbidden.add(new MatchingEdge(restriction.getUserLowId(), restriction.getUserHighId()));
            }
        }

        return solver.solve(new MatchingProblem(matchingParticipants, positive, negative, forbidden));
    }
}
