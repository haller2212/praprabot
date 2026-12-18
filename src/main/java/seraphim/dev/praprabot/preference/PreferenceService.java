package seraphim.dev.praprabot.preference;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.EventNotActiveException;
import seraphim.dev.praprabot.common.exception.InvalidPreferenceException;
import seraphim.dev.praprabot.common.exception.NotRegisteredException;
import seraphim.dev.praprabot.common.exception.PreferenceLimitExceededException;
import seraphim.dev.praprabot.common.exception.PreferencesClosedException;
import seraphim.dev.praprabot.common.time.EventStage;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.ParticipantView;
import seraphim.dev.praprabot.registration.RegistrationService;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class PreferenceService {

    private final EventService eventService;
    private final EventParticipantRepository participants;
    private final PreferenceRepository preferences;
    private final RegistrationService registrationService;
    private final GameProperties properties;
    private final Clock clock;

    @Transactional
    public PreferenceSummary replacePreferences(Participant participant,
                                                Set<Long> positiveTargets,
                                                Set<Long> negativeTargets) {
        requirePersisted(participant);
        Instant now = clock.instant();
        GameEvent event = eventService.findPreferencesEvent().orElseThrow(EventNotActiveException::new);

        if (event.stageAt(now) != EventStage.PREFERENCES) {
            throw new PreferencesClosedException();
        }

        EventParticipant registration = participants.findByEventIdAndParticipantId(
                        event.getId(), participant.getId())
                .orElseThrow(NotRegisteredException::new);
        if (!registration.isRegistered()) {
            throw new PreferencesClosedException();
        }

        Set<Long> positive = normalize(positiveTargets);
        Set<Long> negative = normalize(negativeTargets);

        validateSelf(participant, positive, negative);
        validateDisjoint(positive, negative);
        validateLimits(positive, negative);
        validateTargets(event, positive, negative);

        preferences.deleteAllForParticipant(event.getId(), participant.getId());
        List<Preference> entities = new ArrayList<>(positive.size() + negative.size());
        positive.forEach(targetId ->
                entities.add(new Preference(event.getId(), participant.getId(), targetId,
                        PreferenceValue.POSITIVE, now)));
        negative.forEach(targetId ->
                entities.add(new Preference(event.getId(), participant.getId(), targetId,
                        PreferenceValue.NEGATIVE, now)));
        preferences.saveAll(entities);
        registration.markPreferencesSubmitted(now);

        log.info("Предпочтения сохранены: eventId={}, participantId={}, positive={}, negative={}",
                event.getId(), participant.getId(), positive.size(), negative.size());
        return new PreferenceSummary(event, positive, negative);
    }

    @Transactional(readOnly = true)
    public PreferenceSummary getPreferences(GameEvent event, Participant participant) {
        Set<Long> positive = new HashSet<>();
        Set<Long> negative = new HashSet<>();
        for (Preference preference : preferences.findByEventIdAndParticipantId(
                event.getId(), participant.getId())) {
            if (preference.getValue() == PreferenceValue.POSITIVE) {
                positive.add(preference.getTargetParticipantId());
            } else {
                negative.add(preference.getTargetParticipantId());
            }
        }
        return new PreferenceSummary(event, positive, negative);
    }

    @Transactional(readOnly = true)
    public List<ParticipantView> listCandidates(GameEvent event, Participant participant) {
        return registrationService.listParticipants(event).stream()
                .filter(candidate -> !candidate.participantId().equals(participant.getId()))
                .toList();
    }

    private void validateSelf(Participant participant, Set<Long> positive, Set<Long> negative) {
        if (positive.contains(participant.getId()) || negative.contains(participant.getId())) {
            throw new InvalidPreferenceException("Нельзя указать самого себя");
        }
    }

    private static void validateDisjoint(Set<Long> positive, Set<Long> negative) {
        Set<Long> intersection = new HashSet<>(positive);
        intersection.retainAll(negative);
        if (!intersection.isEmpty()) {
            throw new InvalidPreferenceException(
                    "Нельзя одновременно добавить участника в желаемые и нежелательные");
        }
    }

    private void validateLimits(Set<Long> positive, Set<Long> negative) {
        if (positive.size() > properties.getMaxPositivePreferences()) {
            throw new PreferenceLimitExceededException(
                    PreferenceValue.POSITIVE, properties.getMaxPositivePreferences());
        }
        if (negative.size() > properties.getMaxNegativePreferences()) {
            throw new PreferenceLimitExceededException(
                    PreferenceValue.NEGATIVE, properties.getMaxNegativePreferences());
        }
    }

    private void validateTargets(GameEvent event, Set<Long> positive, Set<Long> negative) {
        Set<Long> targets = new HashSet<>(positive);
        targets.addAll(negative);
        if (targets.isEmpty()) {
            return;
        }
        Set<Long> registered = new HashSet<>(participants.findParticipantIdsByEventIdAndStatus(
                event.getId(), ParticipantStatus.REGISTERED));
        if (!registered.containsAll(targets)) {
            throw new InvalidPreferenceException(
                    "Выбирать можно только зарегистрированных участников этого события");
        }
    }

    private static Set<Long> normalize(Set<Long> targets) {
        if (targets == null || targets.isEmpty()) {
            return Set.of();
        }
        if (targets.stream().anyMatch(Objects::isNull)) {
            throw new InvalidPreferenceException("Некорректный участник в списке предпочтений");
        }
        return Set.copyOf(targets);
    }

    private static void requirePersisted(Participant participant) {
        if (participant.getId() == null) {
            throw new IllegalStateException("Участник должен быть сохранён до изменения предпочтений");
        }
    }
}
