package seraphim.dev.praprabot.admin;

import seraphim.dev.praprabot.pair.PairStatus;

import java.time.Instant;

public record AdminPair(
        long pairId,
        String first,
        String second,
        PairStatus status,
        Instant createdAt,
        Instant dissolvedAt) {
}
