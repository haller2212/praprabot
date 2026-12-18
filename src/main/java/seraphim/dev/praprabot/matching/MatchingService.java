package seraphim.dev.praprabot.matching;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.config.MatchingProperties;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.preference.Preference;
import seraphim.dev.praprabot.preference.PreferenceRepository;
import seraphim.dev.praprabot.preference.PreferenceValue;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Загружает данные события и передаёт их в алгоритм подбора v2.
 */
@Service
@RequiredArgsConstructor
public class MatchingService {

    private final EventParticipantRepository participants;
    private final PreferenceRepository preferences;
    private final PairRepository pairs;
    private final PrayerMatchingSolver solver;
    private final MatchingProperties matchingProperties;

    @Transactional(readOnly = true)
    public MatchingResult computeForEvent(GameEvent event) {
        List<EventParticipant> registered = participants.findWithParticipantByEventIdAndStatusIn(
                event.getId(), List.of(ParticipantStatus.REGISTERED));
        Set<Long> participantIds = new HashSet<>();
        registered.forEach(registration -> participantIds.add(registration.getParticipant().getId()));

        Map<Long, Integer> confirmedCounts = new HashMap<>();
        Map<MatchingEdge, Integer> pastPairs = new HashMap<>();
        for (Pair pair : pairs.findByStatusOrderById(PairStatus.CONFIRMED)) {
            if (participantIds.contains(pair.getParticipant1Id())) {
                confirmedCounts.merge(pair.getParticipant1Id(), 1, Integer::sum);
            }
            if (participantIds.contains(pair.getParticipant2Id())) {
                confirmedCounts.merge(pair.getParticipant2Id(), 1, Integer::sum);
            }
            if (participantIds.contains(pair.getParticipant1Id())
                    && participantIds.contains(pair.getParticipant2Id())) {
                pastPairs.merge(new MatchingEdge(pair.getParticipant1Id(), pair.getParticipant2Id()),
                        1, Integer::sum);
            }
        }

        List<PrayerMatchingParticipant> matchingParticipants = registered.stream()
                .map(registration -> new PrayerMatchingParticipant(
                        registration.getParticipant().getId(),
                        registration.getParticipant().getRegion().getId(),
                        registration.getParticipant().isCrossRegionConsent(),
                        registration.getParticipant().getWaitingPriority(),
                        registration.getTemporaryPriority(),
                        confirmedCounts.getOrDefault(registration.getParticipant().getId(), 0)))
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

        Set<MatchingEdge> forbidden = new HashSet<>();
        for (Pair pair : pairs.findByEventIdAndStatusIn(event.getId(), List.of(PairStatus.DISSOLVED))) {
            if (participantIds.contains(pair.getParticipant1Id())
                    && participantIds.contains(pair.getParticipant2Id())) {
                forbidden.add(new MatchingEdge(pair.getParticipant1Id(), pair.getParticipant2Id()));
            }
        }

        PrayerMatchingProblem problem = new PrayerMatchingProblem(
                matchingParticipants, positive, negative, forbidden, pastPairs,
                event.isCrossRegionEnabled(), matchingProperties.toWeights());
        PrayerMatchingResult result = solver.solve(problem);

        Map<Long, PrayerMatchingParticipant> facts = new HashMap<>();
        matchingParticipants.forEach(participant -> facts.put(participant.participantId(), participant));
        int matchedPriority = 0;
        for (MatchingEdge pair : result.pairs()) {
            for (long participantId : List.of(pair.user1Id(), pair.user2Id())) {
                PrayerMatchingParticipant fact = facts.get(participantId);
                if (fact != null && (fact.waitingPriority() > 0 || fact.temporaryPriority() > 0)) {
                    matchedPriority++;
                }
            }
        }
        PrayerMatchingScore v2 = result.score();
        MatchingScore score = new MatchingScore(
                result.pairs().size(),
                matchedPriority,
                2 * v2.mutualWants() + v2.oneSidedWants(),
                2 * v2.mutualAvoids() + v2.oneSidedAvoids());
        return new MatchingResult(result.pairs(), result.unmatchedUserIds(), score);
    }
}
