package seraphim.dev.praprabot.admin;

import seraphim.dev.praprabot.registration.ParticipantStatus;

import java.time.Instant;

public record AdminParticipant(
        long userId,
        String name,
        ParticipantStatus status,
        boolean priority,
        Instant registeredAt) {
}
