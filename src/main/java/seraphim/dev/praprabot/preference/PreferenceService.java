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
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.ParticipantView;
import seraphim.dev.praprabot.registration.RegistrationService;
import seraphim.dev.praprabot.user.User;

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

    /**
     * Полностью заменяет набор предпочтений участника. Разрешено только в первые
     * 24 часа события и только зарегистрированному участнику.
     */
    @Transactional
    public PreferenceSummary replacePreferences(User user, Set<Long> positiveTargets, Set<Long> negativeTargets) {
        requirePersisted(user);
        Instant now = clock.instant();
        GameEvent event = eventService.findCurrentEvent().orElseThrow(EventNotActiveException::new);

        if (event.stageAt(now) != EventStage.PREFERENCES) {
            throw new PreferencesClosedException();
        }

        EventParticipant participant = participants.findByEventIdAndUserId(event.getId(), user.getId())
                .orElseThrow(NotRegisteredException::new);
        if (!participant.isRegistered()) {
            throw new PreferencesClosedException();
        }

        Set<Long> positive = normalize(positiveTargets);
        Set<Long> negative = normalize(negativeTargets);

        validateSelf(user, positive, negative);
        validateDisjoint(positive, negative);
        validateLimits(positive, negative);
        validateTargets(event, positive, negative);

        preferences.deleteAllForParticipant(event.getId(), user.getId());
        List<Preference> entities = new ArrayList<>(positive.size() + negative.size());
        positive.forEach(targetId ->
                entities.add(new Preference(event.getId(), user.getId(), targetId, PreferenceValue.POSITIVE, now)));
        negative.forEach(targetId ->
                entities.add(new Preference(event.getId(), user.getId(), targetId, PreferenceValue.NEGATIVE, now)));
        preferences.saveAll(entities);
        participant.markPreferencesSubmitted(now);

        log.info("Предпочтения сохранены: eventId={}, userId={}, positive={}, negative={}",
                event.getId(), user.getId(), positive.size(), negative.size());
        return new PreferenceSummary(event, positive, negative);
    }

    @Transactional(readOnly = true)
    public PreferenceSummary getPreferences(GameEvent event, User user) {
        Set<Long> positive = new HashSet<>();
        Set<Long> negative = new HashSet<>();
        for (Preference preference : preferences.findByEventIdAndUserId(event.getId(), user.getId())) {
            if (preference.getValue() == PreferenceValue.POSITIVE) {
                positive.add(preference.getTargetUserId());
            } else {
                negative.add(preference.getTargetUserId());
            }
        }
        return new PreferenceSummary(event, positive, negative);
    }

    /**
     * Участники, доступные для выбора: все активные участники события, кроме самого пользователя.
     */
    @Transactional(readOnly = true)
    public List<ParticipantView> listCandidates(GameEvent event, User user) {
        return registrationService.listParticipants(event).stream()
                .filter(candidate -> !candidate.userId().equals(user.getId()))
                .toList();
    }

    private void validateSelf(User user, Set<Long> positive, Set<Long> negative) {
        if (positive.contains(user.getId()) || negative.contains(user.getId())) {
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
        Set<Long> registered = new HashSet<>(participants.findUserIdsByEventIdAndStatus(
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

    private static void requirePersisted(User user) {
        if (user.getId() == null) {
            throw new IllegalStateException("Пользователь должен быть сохранён до изменения предпочтений");
        }
    }
}
