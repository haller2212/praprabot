package seraphim.dev.praprabot.pair;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PairTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void storesParticipantsInCanonicalOrder() {
        Pair pair = Pair.pending(1L, 20L, 10L, NOW);

        assertThat(pair.getUser1Id()).isEqualTo(10L);
        assertThat(pair.getUser2Id()).isEqualTo(20L);
        assertThat(pair.getStatus()).isEqualTo(PairStatus.PENDING);
        assertThat(pair.isActive()).isTrue();
    }

    @Test
    void rejectsPairWithSameParticipant() {
        assertThatThrownBy(() -> Pair.pending(1L, 10L, 10L, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resolvesPartnerAndDissolutionKeepsHistory() {
        Pair pair = Pair.pending(1L, 10L, 20L, NOW);

        assertThat(pair.partnerOf(10L)).isEqualTo(20L);
        assertThat(pair.partnerOf(20L)).isEqualTo(10L);
        assertThat(pair.involves(10L)).isTrue();
        assertThat(pair.involves(30L)).isFalse();

        pair.confirm(NOW.plusSeconds(60));
        assertThat(pair.getStatus()).isEqualTo(PairStatus.CONFIRMED);
        assertThat(pair.getConfirmedAt()).isEqualTo(NOW.plusSeconds(60));

        pair.dissolve(DissolutionReason.DECLINED, NOW.plusSeconds(120));
        assertThat(pair.getStatus()).isEqualTo(PairStatus.DISSOLVED);
        assertThat(pair.getDissolutionReason()).isEqualTo(DissolutionReason.DECLINED);
        assertThat(pair.isActive()).isFalse();
    }

    @Test
    void restrictionIsCanonicalAndScopedToEvent() {
        PairRestriction restriction = PairRestriction.between(5L, 30L, 10L, RestrictionReason.DECLINED, NOW);

        assertThat(restriction.getUserLowId()).isEqualTo(10L);
        assertThat(restriction.getUserHighId()).isEqualTo(30L);
        assertThat(restriction.getEventId()).isEqualTo(5L);
        assertThatThrownBy(() -> PairRestriction.between(5L, 10L, 10L, RestrictionReason.DECLINED, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
