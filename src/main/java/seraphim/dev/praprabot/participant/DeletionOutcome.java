package seraphim.dev.praprabot.participant;

import java.time.Instant;

public record DeletionOutcome(boolean deferred, Instant dueAt) {
}
