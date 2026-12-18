package seraphim.dev.praprabot.matching;

public record PrayerMatchingParticipant(
        long participantId,
        long regionId,
        boolean crossRegionConsent,
        int waitingPriority,
        int temporaryPriority,
        int confirmedPairs) {

    public PrayerMatchingParticipant {
        if (participantId <= 0) {
            throw new IllegalArgumentException("participantId должен быть положительным");
        }
        if (waitingPriority < 0 || temporaryPriority < 0 || confirmedPairs < 0) {
            throw new IllegalArgumentException("Приоритеты и история не могут быть отрицательными");
        }
    }
}
