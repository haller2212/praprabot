package seraphim.dev.praprabot.matching;

public record PrayerMatchingScore(
        int pairCount,
        int sameRegionPairs,
        int mutualWants,
        int oneSidedWants,
        int mutualAvoids,
        int oneSidedAvoids,
        int repeatedMeetings,
        int newcomerMixedPairs,
        int priorityPoints,
        long qualityScore) {
}
