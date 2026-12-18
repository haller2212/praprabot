package seraphim.dev.praprabot.participant;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ParticipantDraft {
    private boolean self;
    private String lastName;
    private String firstName;
    private String middleName;
    private Long regionId;
    private String contact;
    private boolean crossRegionConsent;
    private Long duplicateOfParticipantId;
    private String distinguishingNote;
}
