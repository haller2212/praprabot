package seraphim.dev.praprabot.matching;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PrayerMatchingSolverTest {

    private final PrayerMatchingSolver solver = new PrayerMatchingSolver();

    @Test
    void sameRegionWinsOverMutualWant() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 20, true, 0, 0, 0),
                participant(3, 10, true, 0, 0, 0),
                participant(4, 20, true, 0, 0, 0));
        Set<DirectedPreference> positive = Set.of(
                new DirectedPreference(1, 2), new DirectedPreference(2, 1));

        PrayerMatchingResult result = solver.solve(problem(participants, positive, Set.of(), Set.of(),
                Map.of(), true));

        assertThat(result.pairs()).containsExactlyInAnyOrder(
                new MatchingEdge(1, 3), new MatchingEdge(2, 4));
        assertThat(result.score().sameRegionPairs()).isEqualTo(2);
    }

    @Test
    void crossRegionPairRequiresConsentOfBoth() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 20, false, 0, 0, 0));

        PrayerMatchingResult withoutConsent = solver.solve(problem(participants, Set.of(), Set.of(),
                Set.of(), Map.of(), true));
        assertThat(withoutConsent.pairs()).isEmpty();

        List<PrayerMatchingParticipant> bothConsent = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 20, true, 0, 0, 0));
        PrayerMatchingResult withConsent = solver.solve(problem(bothConsent, Set.of(), Set.of(),
                Set.of(), Map.of(), true));
        assertThat(withConsent.pairs()).containsExactly(new MatchingEdge(1, 2));
    }

    @Test
    void crossRegionCanBeDisabledByEvent() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 20, true, 0, 0, 0));

        PrayerMatchingResult result = solver.solve(problem(participants, Set.of(), Set.of(),
                Set.of(), Map.of(), false));

        assertThat(result.pairs()).isEmpty();
    }

    @Test
    void mutualWantIsStrongerThanOneSidedWant() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 10, true, 0, 0, 0),
                participant(3, 10, true, 0, 0, 0),
                participant(4, 10, true, 0, 0, 0));
        Set<DirectedPreference> positive = Set.of(
                new DirectedPreference(1, 2), new DirectedPreference(2, 1),
                new DirectedPreference(3, 4));

        PrayerMatchingResult result = solver.solve(problem(participants, positive, Set.of(), Set.of(),
                Map.of(), true));

        assertThat(result.pairs()).containsExactlyInAnyOrder(
                new MatchingEdge(1, 2), new MatchingEdge(3, 4));
        assertThat(result.score().mutualWants()).isEqualTo(1);
        assertThat(result.score().oneSidedWants()).isEqualTo(1);
    }

    @Test
    void mutualAvoidIsPenalized() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 10, true, 0, 0, 0),
                participant(3, 10, true, 0, 0, 0),
                participant(4, 10, true, 0, 0, 0));
        Set<DirectedPreference> negative = Set.of(
                new DirectedPreference(1, 2), new DirectedPreference(2, 1));

        PrayerMatchingResult result = solver.solve(problem(participants, Set.of(), negative, Set.of(),
                Map.of(), true));

        assertThat(result.pairs()).noneMatch(pair -> pair.equals(new MatchingEdge(1, 2)));
        assertThat(result.score().mutualAvoids()).isZero();
    }

    @Test
    void pastMeetingIsAvoidedWhenAlternativesExist() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 1),
                participant(2, 10, true, 0, 0, 1),
                participant(3, 10, true, 0, 0, 0),
                participant(4, 10, true, 0, 0, 0));
        Map<MatchingEdge, Integer> past = Map.of(new MatchingEdge(1, 2), 1);

        PrayerMatchingResult result = solver.solve(problem(participants, Set.of(), Set.of(), Set.of(),
                past, true));

        assertThat(result.pairs()).noneMatch(pair -> pair.equals(new MatchingEdge(1, 2)));
        assertThat(result.score().repeatedMeetings()).isZero();
    }

    @Test
    void newcomerIsPairedWithExperiencedWhenPossible() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 10, true, 0, 0, 0),
                participant(3, 10, true, 0, 0, 1),
                participant(4, 10, true, 0, 0, 1));

        PrayerMatchingResult result = solver.solve(problem(participants, Set.of(), Set.of(), Set.of(),
                Map.of(), true));

        assertThat(result.pairs()).hasSize(2);
        assertThat(result.score().newcomerMixedPairs()).isEqualTo(2);
        for (MatchingEdge pair : result.pairs()) {
            long firstId = pair.user1Id();
            long secondId = pair.user2Id();
            boolean firstNewcomer = firstId <= 2;
            boolean secondNewcomer = secondId <= 2;
            assertThat(firstNewcomer).isNotEqualTo(secondNewcomer);
        }
    }

    @Test
    void waitingPriorityIsConsidered() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 10, true, 0, 0, 0),
                participant(3, 10, true, 1, 0, 0));

        PrayerMatchingResult result = solver.solve(problem(participants, Set.of(), Set.of(), Set.of(),
                Map.of(), true));

        assertThat(result.pairs()).hasSize(1);
        assertThat(result.pairs().getFirst().involves(3)).isTrue();
    }

    @Test
    void temporaryPriorityIsConsidered() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 10, true, 0, 0, 0),
                participant(3, 10, true, 0, 1, 0));

        PrayerMatchingResult result = solver.solve(problem(participants, Set.of(), Set.of(), Set.of(),
                Map.of(), true));

        assertThat(result.pairs()).hasSize(1);
        assertThat(result.pairs().getFirst().involves(3)).isTrue();
    }

    @Test
    void forbiddenPairIsNeverCreated() {
        List<PrayerMatchingParticipant> participants = List.of(
                participant(1, 10, true, 0, 0, 0),
                participant(2, 10, true, 0, 0, 0));

        PrayerMatchingResult result = solver.solve(problem(participants, Set.of(), Set.of(),
                Set.of(new MatchingEdge(1, 2)), Map.of(), true));

        assertThat(result.pairs()).isEmpty();
    }

    private static PrayerMatchingProblem problem(
            List<PrayerMatchingParticipant> participants,
            Set<DirectedPreference> positive,
            Set<DirectedPreference> negative,
            Set<MatchingEdge> forbidden,
            Map<MatchingEdge, Integer> past,
            boolean crossRegionEnabled) {
        return new PrayerMatchingProblem(participants, positive, negative, forbidden, past,
                crossRegionEnabled, MatchingWeights.defaults());
    }

    private static PrayerMatchingParticipant participant(long id, long region, boolean consent,
                                                       int waitingPriority, int temporaryPriority,
                                                       int confirmedPairs) {
        return new PrayerMatchingParticipant(id, region, consent, waitingPriority, temporaryPriority,
                confirmedPairs);
    }
}
