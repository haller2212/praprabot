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
import java.util.Objects;
import java.util.Set;

/**
 * Точный алгоритм формирования пар (ТЗ §6).
 *
 * <p>Задача сводится к поиску паросочетания максимального веса в общем графе
 * (алгоритм Blossom V). Лексикографическая цель кодируется весами так, что
 * каждый следующий критерий строго доминирует над суммой всех младших:
 * <ol>
 *   <li>количество пар;</li>
 *   <li>количество приоритетных участников, получивших пару;</li>
 *   <li>сумма удовлетворённых положительных предпочтений;</li>
 *   <li>минимум сработавших отрицательных предпочтений.</li>
 * </ol>
 *
 * <p>Класс не зависит от Spring и JPA — это чистый алгоритм, который можно
 * тестировать на списках идентификаторов.
 */
public final class MatchingSolver {

    /**
     * Сумма весов должна точно представима в double, иначе Blossom V может
     * сравнить веса неточно. Для реальных групп (10–20 человек) запас огромный.
     */
    private static final long MAX_EXACT_DOUBLE_SUM = 1L << 53;

    private static final int MAX_PARTICIPANTS = 10_000;

    public MatchingResult solve(MatchingProblem problem) {
        Objects.requireNonNull(problem, "problem");

        List<MatchingParticipant> participants = problem.participants().stream()
                .sorted(Comparator.comparingLong(MatchingParticipant::userId))
                .toList();
        ensureUniqueParticipants(participants);
        if (participants.size() > MAX_PARTICIPANTS) {
            throw new IllegalArgumentException("Слишком много участников для подбора: " + participants.size());
        }

        Map<Long, Boolean> priorities = new HashMap<>();
        participants.forEach(participant -> priorities.put(participant.userId(), participant.priority()));

        validateReferences(problem, priorities.keySet());

        int count = participants.size();
        if (count < 2) {
            return emptyResult(participants);
        }

        Weights weights = Weights.forParticipants(count);
        long maxTotal = Math.multiplyExact(Math.max(1, count / 2),
                weights.pair() + 2 * weights.priority() + 2 * weights.positive());
        if (maxTotal > MAX_EXACT_DOUBLE_SUM) {
            throw new IllegalArgumentException(
                    "Слишком много участников для точного подбора: " + count);
        }

        // Blossom V добавляет служебные вершины при сведении к perfect matching,
        // поэтому графу нужен поставщик вершин с уникальными идентификаторами.
        java.util.concurrent.atomic.AtomicLong dummyIds =
                new java.util.concurrent.atomic.AtomicLong(participants.get(count - 1).userId());
        Graph<Long, DefaultWeightedEdge> graph = new SimpleWeightedGraph<>(
                dummyIds::incrementAndGet, DefaultWeightedEdge::new);
        participants.forEach(participant -> graph.addVertex(participant.userId()));
        Set<Long> realParticipantIds = participants.stream()
                .map(MatchingParticipant::userId)
                .collect(java.util.stream.Collectors.toSet());

        for (int i = 0; i < count; i++) {
            for (int j = i + 1; j < count; j++) {
                long first = participants.get(i).userId();
                long second = participants.get(j).userId();
                MatchingEdge pair = new MatchingEdge(first, second);
                if (problem.forbiddenPairs().contains(pair)) {
                    continue;
                }

                long priorityHits = (priorities.get(first) ? 1 : 0) + (priorities.get(second) ? 1 : 0);
                long positiveHits = countDirected(problem.positivePreferences(), first, second);
                long negativeHits = countDirected(problem.negativePreferences(), first, second);

                long weight = weights.pair()
                        + weights.priority() * priorityHits
                        + weights.positive() * positiveHits
                        - weights.negative() * negativeHits;
                if (weight <= 0) {
                    throw new IllegalStateException("Вес пары должен быть положительным");
                }

                DefaultWeightedEdge edge = graph.addEdge(first, second);
                graph.setEdgeWeight(edge, (double) weight);
            }
        }

        if (graph.edgeSet().isEmpty()) {
            return emptyResult(participants);
        }

        MatchingAlgorithm.Matching<Long, DefaultWeightedEdge> matching =
                new KolmogorovWeightedMatching<>(graph, ObjectiveSense.MAXIMIZE).getMatching();

        List<MatchingEdge> pairs = new ArrayList<>();
        Set<Long> matched = new HashSet<>();
        int matchedPriority = 0;
        int positiveHits = 0;
        int negativeHits = 0;

        for (DefaultWeightedEdge edge : matching.getEdges()) {
            long first = graph.getEdgeSource(edge);
            long second = graph.getEdgeTarget(edge);
            if (!realParticipantIds.contains(first) || !realParticipantIds.contains(second)) {
                continue;
            }
            pairs.add(new MatchingEdge(first, second));
            matched.add(first);
            matched.add(second);
            matchedPriority += (priorities.get(first) ? 1 : 0) + (priorities.get(second) ? 1 : 0);
            positiveHits += countDirected(problem.positivePreferences(), first, second);
            negativeHits += countDirected(problem.negativePreferences(), first, second);
        }

        pairs.sort(Comparator.comparingLong(MatchingEdge::user1Id)
                .thenComparingLong(MatchingEdge::user2Id));

        List<Long> unmatched = participants.stream()
                .map(MatchingParticipant::userId)
                .filter(userId -> !matched.contains(userId))
                .sorted()
                .toList();

        MatchingScore score = new MatchingScore(pairs.size(), matchedPriority, positiveHits, negativeHits);
        return new MatchingResult(pairs, unmatched, score);
    }

    private static long countDirected(Set<DirectedPreference> preferences, long first, long second) {
        long hits = 0;
        if (preferences.contains(new DirectedPreference(first, second))) {
            hits++;
        }
        if (preferences.contains(new DirectedPreference(second, first))) {
            hits++;
        }
        return hits;
    }

    private static void ensureUniqueParticipants(List<MatchingParticipant> participants) {
        Set<Long> seen = new HashSet<>();
        for (MatchingParticipant participant : participants) {
            if (!seen.add(participant.userId())) {
                throw new IllegalArgumentException("Дублирующийся участник: " + participant.userId());
            }
        }
    }

    private static void validateReferences(MatchingProblem problem, Set<Long> participantIds) {
        for (DirectedPreference preference : problem.positivePreferences()) {
            validateReference(preference.sourceUserId(), participantIds, "положительного предпочтения");
            validateReference(preference.targetUserId(), participantIds, "положительного предпочтения");
        }
        for (DirectedPreference preference : problem.negativePreferences()) {
            validateReference(preference.sourceUserId(), participantIds, "отрицательного предпочтения");
            validateReference(preference.targetUserId(), participantIds, "отрицательного предпочтения");
        }
        for (MatchingEdge pair : problem.forbiddenPairs()) {
            validateReference(pair.user1Id(), participantIds, "запрета");
            validateReference(pair.user2Id(), participantIds, "запрета");
        }
    }

    private static void validateReference(long userId, Set<Long> participantIds, String source) {
        if (!participantIds.contains(userId)) {
            throw new IllegalArgumentException(
                    "Участник " + userId + " из " + source + " отсутствует в списке подбора");
        }
    }

    private static MatchingResult emptyResult(List<MatchingParticipant> participants) {
        List<Long> unmatched = participants.stream()
                .map(MatchingParticipant::userId)
                .sorted()
                .toList();
        return new MatchingResult(List.of(), unmatched, new MatchingScore(0, 0, 0, 0));
    }

    /**
     * Веса критериев. Младшие критерии не могут перевесить старший, потому что
     * единица старшего критерия больше максимально возможного суммарного вклада
     * всех младших.
     */
    private record Weights(long pair, long positive, long priority, long negative) {

        static Weights forParticipants(int participantCount) {
            try {
                long maxPairs = Math.max(1, participantCount / 2);
                long negative = 1;
                long positive = Math.addExact(Math.multiplyExact(2 * maxPairs, negative), 1);
                long priority = Math.addExact(
                        Math.multiplyExact(2 * maxPairs, Math.addExact(positive, negative)), 1);
                long pair = Math.addExact(
                        Math.multiplyExact(2 * maxPairs,
                                Math.addExact(Math.addExact(priority, positive), negative)), 1);
                return new Weights(pair, positive, priority, negative);
            } catch (ArithmeticException e) {
                throw new IllegalArgumentException("Слишком много участников для подбора", e);
            }
        }
    }
}
