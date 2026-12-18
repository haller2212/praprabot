package seraphim.dev.praprabot.matching;

import org.jgrapht.Graph;
import org.jgrapht.alg.interfaces.MatchingAlgorithm;
import org.jgrapht.alg.matching.blossom.v5.KolmogorovWeightedMatching;
import org.jgrapht.alg.matching.blossom.v5.ObjectiveSense;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.jgrapht.graph.SimpleWeightedGraph;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Алгоритм подбора v2. Лексикографические уровни:
 * 1) максимум пар; 2) максимум пар внутри одного региона; 3) взвешенное
 * качество: взаимные и односторонние «Хочу», штрафы за «Не хочу», повторы пар,
 * новички с опытными, приоритеты ожидания и временные приоритеты.
 */
public final class PrayerMatchingSolver {

    private static final long MAX_EXACT_DOUBLE_SUM = 1L << 53;
    private static final int MAX_PARTICIPANTS = 10_000;

    public PrayerMatchingResult solve(PrayerMatchingProblem problem) {
        List<PrayerMatchingParticipant> participants = problem.participants().stream()
                .sorted(Comparator.comparingLong(PrayerMatchingParticipant::participantId))
                .toList();
        ensureUnique(participants);
        if (participants.size() > MAX_PARTICIPANTS) {
            throw new IllegalArgumentException("Слишком много участников для подбора");
        }
        Set<Long> ids = participants.stream()
                .map(PrayerMatchingParticipant::participantId)
                .collect(Collectors.toSet());
        validateReferences(problem, ids);

        Map<Long, PrayerMatchingParticipant> byId = participants.stream()
                .collect(Collectors.toMap(PrayerMatchingParticipant::participantId, p -> p));
        MatchingWeights weights = problem.weights();

        List<Candidate> candidates = new ArrayList<>();
        long maxAbsQuality = 0;
        for (int i = 0; i < participants.size(); i++) {
            for (int j = i + 1; j < participants.size(); j++) {
                PrayerMatchingParticipant first = participants.get(i);
                PrayerMatchingParticipant second = participants.get(j);
                MatchingEdge edge = new MatchingEdge(first.participantId(), second.participantId());
                if (problem.forbiddenPairs().contains(edge)) {
                    continue;
                }
                boolean sameRegion = first.regionId() == second.regionId();
                if (!sameRegion && (!problem.crossRegionEnabled()
                        || !first.crossRegionConsent() || !second.crossRegionConsent())) {
                    continue;
                }
                long quality = quality(first, second, edge, problem, weights);
                maxAbsQuality = Math.max(maxAbsQuality, Math.abs(quality));
                candidates.add(new Candidate(edge, quality, sameRegion));
            }
        }
        if (candidates.isEmpty()) {
            return empty(participants);
        }

        int maxPairs = Math.max(1, participants.size() / 2);
        long regionUnit = Math.addExact(Math.multiplyExact(2L * maxPairs, maxAbsQuality), 1);
        long pairUnit = Math.addExact(
                Math.addExact(Math.multiplyExact(maxPairs, regionUnit),
                        Math.multiplyExact(2L * maxPairs, maxAbsQuality)), 1);
        long maxTotal = Math.multiplyExact(maxPairs, Math.addExact(pairUnit, regionUnit + maxAbsQuality));
        if (maxTotal > MAX_EXACT_DOUBLE_SUM) {
            throw new IllegalArgumentException("Слишком много участников для точного подбора");
        }

        AtomicLong dummyIds = new AtomicLong(participants.getLast().participantId());
        Graph<Long, DefaultWeightedEdge> graph = new SimpleWeightedGraph<>(
                dummyIds::incrementAndGet, DefaultWeightedEdge::new);
        participants.forEach(p -> graph.addVertex(p.participantId()));
        for (Candidate candidate : candidates) {
            long weight = pairUnit + (candidate.sameRegion() ? regionUnit : 0) + candidate.quality();
            if (weight <= 0) {
                throw new IllegalStateException("Вес пары должен быть положительным");
            }
            DefaultWeightedEdge edge = graph.addEdge(
                    candidate.edge().user1Id(), candidate.edge().user2Id());
            graph.setEdgeWeight(edge, (double) weight);
        }

        MatchingAlgorithm.Matching<Long, DefaultWeightedEdge> matching =
                new KolmogorovWeightedMatching<>(graph, ObjectiveSense.MAXIMIZE).getMatching();

        List<MatchingEdge> pairs = new ArrayList<>();
        Set<Long> matched = new HashSet<>();
        int sameRegionPairs = 0;
        int mutualWants = 0;
        int oneSidedWants = 0;
        int mutualAvoids = 0;
        int oneSidedAvoids = 0;
        int repeatedMeetings = 0;
        int newcomerMixedPairs = 0;
        int priorityPoints = 0;
        long qualityScore = 0;
        for (DefaultWeightedEdge edge : matching.getEdges()) {
            long firstId = graph.getEdgeSource(edge);
            long secondId = graph.getEdgeTarget(edge);
            if (!ids.contains(firstId) || !ids.contains(secondId)) {
                continue;
            }
            MatchingEdge pair = new MatchingEdge(firstId, secondId);
            prayerPairFacts pairFacts = facts(byId.get(firstId), byId.get(secondId), pair, problem, weights);
            pairs.add(pair);
            matched.add(firstId);
            matched.add(secondId);
            if (pairFacts.sameRegion()) {
                sameRegionPairs++;
            }
            mutualWants += pairFacts.mutualWants();
            oneSidedWants += pairFacts.oneSidedWants();
            mutualAvoids += pairFacts.mutualAvoids();
            oneSidedAvoids += pairFacts.oneSidedAvoids();
            repeatedMeetings += pairFacts.pastMeetings();
            newcomerMixedPairs += pairFacts.newcomerMixed();
            priorityPoints += pairFacts.priorityPoints();
            qualityScore += pairFacts.quality();
        }
        pairs.sort(Comparator.comparingLong(MatchingEdge::user1Id).thenComparingLong(MatchingEdge::user2Id));
        List<Long> unmatched = participants.stream()
                .map(PrayerMatchingParticipant::participantId)
                .filter(id -> !matched.contains(id))
                .sorted()
                .toList();
        PrayerMatchingScore score = new PrayerMatchingScore(pairs.size(), sameRegionPairs, mutualWants,
                oneSidedWants, mutualAvoids, oneSidedAvoids, repeatedMeetings, newcomerMixedPairs,
                priorityPoints, qualityScore);
        return new PrayerMatchingResult(pairs, unmatched, score);
    }

    private static long quality(PrayerMatchingParticipant first, PrayerMatchingParticipant second,
                                MatchingEdge edge, PrayerMatchingProblem problem, MatchingWeights weights) {
        return facts(first, second, edge, problem, weights).quality();
    }

    private static prayerPairFacts facts(PrayerMatchingParticipant first, PrayerMatchingParticipant second,
                                         MatchingEdge edge, PrayerMatchingProblem problem,
                                         MatchingWeights weights) {
        boolean firstWants = problem.positivePreferences().contains(
                new DirectedPreference(first.participantId(), second.participantId()));
        boolean secondWants = problem.positivePreferences().contains(
                new DirectedPreference(second.participantId(), first.participantId()));
        boolean firstAvoids = problem.negativePreferences().contains(
                new DirectedPreference(first.participantId(), second.participantId()));
        boolean secondAvoids = problem.negativePreferences().contains(
                new DirectedPreference(second.participantId(), first.participantId()));
        int mutualWants = firstWants && secondWants ? 1 : 0;
        int oneSidedWants = firstWants ^ secondWants ? 1 : 0;
        int mutualAvoids = firstAvoids && secondAvoids ? 1 : 0;
        int oneSidedAvoids = firstAvoids ^ secondAvoids ? 1 : 0;
        int pastMeetings = problem.pastPairCounts().getOrDefault(edge, 0);
        int newcomerMixed = (first.confirmedPairs() == 0) ^ (second.confirmedPairs() == 0) ? 1 : 0;
        int priorityPoints = first.waitingPriority() + second.waitingPriority()
                + first.temporaryPriority() + second.temporaryPriority();
        long quality = weights.mutualWant() * mutualWants
                + weights.oneSidedWant() * oneSidedWants
                - weights.mutualAvoid() * mutualAvoids
                - weights.oneSidedAvoid() * oneSidedAvoids
                - weights.repeatPair() * pastMeetings
                - weights.repeatExtra() * Math.max(0, pastMeetings - 1)
                + weights.newcomerMixed() * newcomerMixed
                + weights.waitingPriority() * (first.waitingPriority() + second.waitingPriority())
                + weights.temporaryPriority() * (first.temporaryPriority() + second.temporaryPriority());
        boolean sameRegion = first.regionId() == second.regionId();
        return new prayerPairFacts(quality, sameRegion, mutualWants, oneSidedWants, mutualAvoids,
                oneSidedAvoids, pastMeetings, newcomerMixed, priorityPoints);
    }

    private static void ensureUnique(List<PrayerMatchingParticipant> participants) {
        Set<Long> seen = new HashSet<>();
        for (PrayerMatchingParticipant participant : participants) {
            if (!seen.add(participant.participantId())) {
                throw new IllegalArgumentException("Дублирующийся участник: " + participant.participantId());
            }
        }
    }

    private static void validateReferences(PrayerMatchingProblem problem, Set<Long> ids) {
        for (DirectedPreference preference : problem.positivePreferences()) {
            validateReference(preference.sourceUserId(), ids);
            validateReference(preference.targetUserId(), ids);
        }
        for (DirectedPreference preference : problem.negativePreferences()) {
            validateReference(preference.sourceUserId(), ids);
            validateReference(preference.targetUserId(), ids);
        }
        for (MatchingEdge pair : problem.forbiddenPairs()) {
            validateReference(pair.user1Id(), ids);
            validateReference(pair.user2Id(), ids);
        }
        for (MatchingEdge pair : problem.pastPairCounts().keySet()) {
            validateReference(pair.user1Id(), ids);
            validateReference(pair.user2Id(), ids);
        }
    }

    private static void validateReference(long userId, Set<Long> ids) {
        if (!ids.contains(userId)) {
            throw new IllegalArgumentException("Участник " + userId + " отсутствует в списке подбора");
        }
    }

    private static PrayerMatchingResult empty(List<PrayerMatchingParticipant> participants) {
        List<Long> unmatched = participants.stream()
                .map(PrayerMatchingParticipant::participantId)
                .sorted()
                .toList();
        return new PrayerMatchingResult(List.of(), unmatched,
                new PrayerMatchingScore(0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
    }

    private record Candidate(MatchingEdge edge, long quality, boolean sameRegion) {
    }

    private record prayerPairFacts(long quality, boolean sameRegion, int mutualWants, int oneSidedWants,
                                   int mutualAvoids, int oneSidedAvoids, int pastMeetings,
                                   int newcomerMixed, int priorityPoints) {
    }
}
