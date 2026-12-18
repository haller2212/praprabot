package seraphim.dev.praprabot.listing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "event_list_entries",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_event_list_entries_viewer_number",
                        columnNames = {"list_version_id", "viewer_participant_id", "number"}),
                @UniqueConstraint(name = "uq_event_list_entries_viewer_target",
                        columnNames = {"list_version_id", "viewer_participant_id", "participant_id"})
        })
@Getter
@Setter
@NoArgsConstructor
public class EventListEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "list_version_id", nullable = false)
    private Long listVersionId;

    @Column(name = "viewer_participant_id", nullable = false)
    private Long viewerParticipantId;

    @Column(name = "participant_id", nullable = false)
    private Long participantId;

    @Column(nullable = false)
    private int number;

    public EventListEntry(long listVersionId, long viewerParticipantId, long participantId, int number) {
        this.listVersionId = listVersionId;
        this.viewerParticipantId = viewerParticipantId;
        this.participantId = participantId;
        this.number = number;
    }
}
