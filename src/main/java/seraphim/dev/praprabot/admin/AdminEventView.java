package seraphim.dev.praprabot.admin;

import seraphim.dev.praprabot.common.time.EventStage;
import seraphim.dev.praprabot.event.GameEvent;

public record AdminEventView(
        GameEvent event,
        EventStage stage,
        long registered,
        long matched,
        long confirmed,
        long withoutPair,
        long pendingPairs,
        long confirmedPairs,
        long dissolvedPairs) {
}
