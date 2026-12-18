package seraphim.dev.praprabot.participant;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class ParticipantService {

    private static final List<ParticipantStatus> ACTIVE_REGISTRATION_STATUSES = List.of(
            ParticipantStatus.REGISTERED,
            ParticipantStatus.MATCHED,
            ParticipantStatus.CONFIRMED);

    private final ParticipantRepository participants;
    private final EventParticipantRepository registrations;
    private final Clock clock;

    @Transactional
    public Participant create(User representative, boolean self, String lastName, String firstName,
                              String middleName, Region region, String contact, boolean crossRegionConsent,
                              String distinguishingNote) {
        Instant now = clock.instant();
        Participant participant = new Participant(
                lastName.trim(), firstName.trim(), blankToNull(middleName), region,
                contact.trim(), crossRegionConsent, representative, self ? representative : null, now);
        participant.setDistinguishingNote(blankToNull(distinguishingNote));
        Participant saved = participants.save(participant);
        log.info("Участник создан: participantId={}, representativeUserId={}, self={}",
                saved.getId(), representative.getId(), self);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Participant> listOwned(User user) {
        return participants.findByRepresentativeIdAndDeletedAtIsNullOrderByLastNameAscFirstNameAsc(user.getId());
    }

    @Transactional(readOnly = true)
    public Optional<Participant> findOwned(User user, long participantId) {
        return participants.findByIdAndDeletedAtIsNull(participantId)
                .filter(participant -> participant.getRepresentative() != null
                        && participant.getRepresentative().getId().equals(user.getId()));
    }

    @Transactional(readOnly = true)
    public List<Participant> duplicateCandidates(String lastName, String firstName) {
        return participants.findByLastNameIgnoreCaseAndFirstNameIgnoreCaseAndDeletedAtIsNull(
                lastName.trim(), firstName.trim());
    }

    @Transactional(readOnly = true)
    public boolean hasActiveRegistrations(Participant participant) {
        return !registrations.findByParticipantIdAndStatusIn(
                participant.getId(), ACTIVE_REGISTRATION_STATUSES).isEmpty();
    }

    @Transactional
    public Participant reassignRepresentative(Participant participant, User newRepresentative, boolean self) {
        Instant now = clock.instant();
        participant.setRepresentative(newRepresentative);
        if (self) {
            participant.setTelegramAccount(newRepresentative);
        }
        participant.setUpdatedAt(now);
        return participants.save(participant);
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
