package seraphim.dev.praprabot.admin;

import seraphim.dev.praprabot.participant.Participant;

public record AdminParticipantDetails(
        Participant participant,
        String regionName,
        long activeRegistrations) {
}
