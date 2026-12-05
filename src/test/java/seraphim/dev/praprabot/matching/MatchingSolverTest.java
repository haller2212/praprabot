package seraphim.dev.praprabot.matching;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MatchingSolverTest {

    private final MatchingSolver solver = new MatchingSolver();

    @Test
    void returnsEmptyResultForEmptyProblem() {
        MatchingResult result = solver.solve(MatchingProblem.empty());

        assertThat(result.pairs()).isEmpty();
        assertThat(result.unmatchedUserIds()).isEmpty();
        assertThat(result.score()).isEqualTo(new MatchingScore(0, 0, 0, 0));
    }

    @Test
    void leavesSingleParticipantUnmatched() {
        MatchingResult result = solver.solve(problem(List.of(p(1, false)), Set.of(), Set.of(), Set.of()));

        assertThat(result.pairs()).isEmpty();
        assertThat(result.unmatchedUserIds()).containsExactly(1L);
    }

    @Test
    void pairsTwoParticipantsWithoutPreferences() {
        MatchingResult result = solver.solve(problem(List.of(p(1, false), p(2, false)),
                Set.of(), Set.of(), Set.of()));

        assertThat(result.pairs()).containsExactly(new MatchingEdge(1, 2));
        assertThat(result.unmatchedUserIds()).isEmpty();
        assertThat(result.score()).isEqualTo(new MatchingScore(1, 0, 0, 0));
    }

    @Test
    void formsMaximumNumberOfPairsWithOddGroup() {
        MatchingResult result = solver.solve(problem(
                List.of(p(1, false), p(2, false), p(3, false)),
                Set.of(), Set.of(), Set.of()));

        assertThat(result.pairs()).hasSize(1);
        assertThat(result.unmatchedUserIds()).hasSize(1);
        assertThat(result.score().pairCount()).isEqualTo(1);
    }

    @Test
    void respectsForbiddenPairs() {
        MatchingResult result = solver.solve(problem(
                List.of(p(1, false), p(2, false)),
                Set.of(), Set.of(), Set.of(new MatchingEdge(1, 2))));

        assertThat(result.pairs()).isEmpty();
        assertThat(result.unmatchedUserIds()).containsExactly(1L, 2L);
    }

    @Test
    void maximizesPairCountBeforePositivePreferences() {
        // Пара 1–2 желанна, но тогда 3 и 4 останутся без пары: 3–4 запрещены.
        // Лексикографический приоритет требует два пары, а не одну «желанную».
        MatchingResult result = solver.solve(problem(
                List.of(p(1, false), p(2, false), p(3, false), p(4, false)),
                Set.of(new DirectedPreference(1, 2)),
                Set.of(),
                Set.of(new MatchingEdge(3, 4))));

        assertThat(result.pairs()).hasSize(2);
        assertThat(result.pairs()).doesNotContain(new MatchingEdge(1, 2));
        assertThat(result.score().satisfiedPositivePreferences()).isZero();
    }

    @Test
    void matchesPriorityParticipantBeforeSatisfyingPreference() {
        // В тройке можно сформировать только одну пару. Приоритетный участник 1
        // должен получить пару, даже если из-за этого не сбудется предпочтение 2–3.
        MatchingResult result = solver.solve(problem(
                List.of(p(1, true), p(2, false), p(3, false)),
                Set.of(new DirectedPreference(2, 3)),
                Set.of(), Set.of()));

        assertThat(result.pairs()).hasSize(1);
        assertThat(result.pairs().getFirst().involves(1L)).isTrue();
        assertThat(result.score().matchedPriorityParticipants()).isEqualTo(1);
        assertThat(result.score().satisfiedPositivePreferences()).isZero();
    }

    @Test
    void prefersPositivePreferencesOverNegativeHits() {
        MatchingResult result = solver.solve(problem(
                List.of(p(1, false), p(2, false), p(3, false), p(4, false)),
                Set.of(new DirectedPreference(1, 3), new DirectedPreference(2, 4)),
                Set.of(new DirectedPreference(1, 2), new DirectedPreference(2, 1)),
                Set.of()));

        assertThat(result.pairs()).containsExactlyInAnyOrder(
                new MatchingEdge(1, 3), new MatchingEdge(2, 4));
        assertThat(result.score()).isEqualTo(new MatchingScore(2, 0, 2, 0));
    }

    @Test
    void minimizesNegativeHitsWhenCardinalityIsFixed() {
        MatchingResult result = solver.solve(problem(
                List.of(p(1, false), p(2, false), p(3, false), p(4, false)),
                Set.of(),
                Set.of(new DirectedPreference(1, 2)),
                Set.of()));

        assertThat(result.pairs()).hasSize(2);
        assertThat(result.pairs()).doesNotContain(new MatchingEdge(1, 2));
        assertThat(result.score().negativePreferenceHits()).isZero();
    }

    @Test
    void countsMutualPositivePreferenceTwice() {
        MatchingResult result = solver.solve(problem(
                List.of(p(1, false), p(2, false)),
                Set.of(new DirectedPreference(1, 2), new DirectedPreference(2, 1)),
                Set.of(), Set.of()));

        assertThat(result.score().satisfiedPositivePreferences()).isEqualTo(2);
    }

    @Test
    void reportsUnavoidableNegativeHit() {
        MatchingResult result = solver.solve(problem(
                List.of(p(1, false), p(2, false)),
                Set.of(),
                Set.of(new DirectedPreference(1, 2)),
                Set.of()));

        assertThat(result.pairs()).containsExactly(new MatchingEdge(1, 2));
        assertThat(result.score().negativePreferenceHits()).isEqualTo(1);
    }

    @Test
    void validatesProblemReferences() {
        List<MatchingParticipant> participants = List.of(p(1, false), p(2, false));

        assertThatThrownBy(() -> solver.solve(problem(participants,
                Set.of(new DirectedPreference(1, 99)), Set.of(), Set.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("отсутствует");

        assertThatThrownBy(() -> solver.solve(problem(participants,
                Set.of(), Set.of(), Set.of(new MatchingEdge(1, 99)))))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> solver.solve(problem(List.of(p(1, false), p(1, false)),
                Set.of(), Set.of(), Set.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Дублирующийся");
    }

    @Test
    void handlesLargeGroupWithoutRestrictions() {
        List<MatchingParticipant> participants = new ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            participants.add(p(i, i % 5 == 0));
        }

        MatchingResult result = solver.solve(problem(participants, Set.of(), Set.of(), Set.of()));

        assertThat(result.pairs()).hasSize(10);
        assertThat(result.unmatchedUserIds()).isEmpty();
        assertThat(result.score().matchedPriorityParticipants()).isEqualTo(4);
    }

    @Test
    void matchesBruteForceOnRandomSmallProblems() {
        Random random = new Random(20261205L);
        for (int iteration = 0; iteration < 200; iteration++) {
            int size = 2 + random.nextInt(5);
            List<MatchingParticipant> participants = new ArrayList<>();
            for (int id = 1; id <= size; id++) {
                participants.add(p(id, random.nextDouble() < 0.3));
            }

            Set<DirectedPreference> positive = new HashSet<>();
            Set<DirectedPreference> negative = new HashSet<>();
            Set<MatchingEdge> forbidden = new HashSet<>();
            for (int first = 1; first <= size; first++) {
                for (int second = 1; second <= size; second++) {
                    if (first == second) {
                        continue;
                    }
                    if (random.nextDouble() < 0.15) {
                        positive.add(new DirectedPreference(first, second));
                    }
                    if (random.nextDouble() < 0.1) {
                        negative.add(new DirectedPreference(first, second));
                    }
                }
            }
            for (int first = 1; first <= size; first++) {
                for (int second = first + 1; second <= size; second++) {
                    if (random.nextDouble() < 0.2) {
                        forbidden.add(new MatchingEdge(first, second));
                    }
                }
            }

            MatchingProblem problem = problem(participants, positive, negative, forbidden);
            MatchingResult result = solver.solve(problem);
            MatchingScore expected = bruteForce(problem);

            assertThat(result.score())
                    .as("итерация %d, участники=%d, запреты=%s", iteration, size, forbidden)
                    .isEqualTo(expected);
            assertThat(result.unmatchedUserIds())
                    .hasSize(size - 2 * result.score().pairCount());
            assertThat(validMatching(result, forbidden)).isTrue();
        }
    }

    private static boolean validMatching(MatchingResult result, Set<MatchingEdge> forbidden) {
        Set<Long> used = new HashSet<>();
        for (MatchingEdge pair : result.pairs()) {
            if (forbidden.contains(pair)) {
                return false;
            }
            if (!used.add(pair.user1Id()) || !used.add(pair.user2Id())) {
                return false;
            }
        }
        return true;
    }

    private static MatchingScore bruteForce(MatchingProblem problem) {
        List<MatchingParticipant> participants = problem.participants().stream()
                .sorted(java.util.Comparator.comparingLong(MatchingParticipant::userId))
                .toList();
        List<MatchingEdge> current = new ArrayList<>();
        MatchingScore[] best = {new MatchingScore(0, 0, 0, 0)};
        search(participants, problem, 0, new boolean[participants.size()], current, best);
        return best[0];
    }

    private static void search(List<MatchingParticipant> participants,
                               MatchingProblem problem,
                               int start,
                               boolean[] used,
                               List<MatchingEdge> current,
                               MatchingScore[] best) {
        int index = start;
        while (index < participants.size() && used[index]) {
            index++;
        }
        if (index == participants.size()) {
            MatchingScore score = scoreOf(participants, current, problem);
            if (isBetter(score, best[0])) {
                best[0] = score;
            }
            return;
        }

        used[index] = true;
        search(participants, problem, index + 1, used, current, best);
        used[index] = false;

        for (int partner = index + 1; partner < participants.size(); partner++) {
            if (used[partner]) {
                continue;
            }
            MatchingEdge pair = new MatchingEdge(
                    participants.get(index).userId(), participants.get(partner).userId());
            if (problem.forbiddenPairs().contains(pair)) {
                continue;
            }
            used[index] = true;
            used[partner] = true;
            current.add(pair);
            search(participants, problem, index + 1, used, current, best);
            current.remove(current.size() - 1);
            used[index] = false;
            used[partner] = false;
        }
    }

    private static MatchingScore scoreOf(List<MatchingParticipant> participants,
                                         List<MatchingEdge> pairs,
                                         MatchingProblem problem) {
        int priority = 0;
        int positive = 0;
        int negative = 0;
        for (MatchingEdge pair : pairs) {
            long first = pair.user1Id();
            long second = pair.user2Id();
            priority += participants.stream()
                    .filter(p -> p.userId() == first || p.userId() == second)
                    .mapToInt(p -> p.priority() ? 1 : 0)
                    .sum();
            positive += directedCount(problem.positivePreferences(), first, second);
            negative += directedCount(problem.negativePreferences(), first, second);
        }
        return new MatchingScore(pairs.size(), priority, positive, negative);
    }

    private static int directedCount(Set<DirectedPreference> preferences, long first, long second) {
        int count = 0;
        if (preferences.contains(new DirectedPreference(first, second))) {
            count++;
        }
        if (preferences.contains(new DirectedPreference(second, first))) {
            count++;
        }
        return count;
    }

    private static boolean isBetter(MatchingScore candidate, MatchingScore best) {
        if (candidate.pairCount() != best.pairCount()) {
            return candidate.pairCount() > best.pairCount();
        }
        if (candidate.matchedPriorityParticipants() != best.matchedPriorityParticipants()) {
            return candidate.matchedPriorityParticipants() > best.matchedPriorityParticipants();
        }
        if (candidate.satisfiedPositivePreferences() != best.satisfiedPositivePreferences()) {
            return candidate.satisfiedPositivePreferences() > best.satisfiedPositivePreferences();
        }
        return candidate.negativePreferenceHits() < best.negativePreferenceHits();
    }

    private static MatchingParticipant p(long id, boolean priority) {
        return new MatchingParticipant(id, priority);
    }

    private static MatchingProblem problem(List<MatchingParticipant> participants,
                                           Set<DirectedPreference> positive,
                                           Set<DirectedPreference> negative,
                                           Set<MatchingEdge> forbidden) {
        return new MatchingProblem(participants, positive, negative, forbidden);
    }
}
