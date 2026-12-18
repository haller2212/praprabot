package seraphim.dev.praprabot.preference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import seraphim.dev.praprabot.common.config.GameProperties;
import seraphim.dev.praprabot.common.exception.InvalidPreferenceException;
import seraphim.dev.praprabot.common.exception.PreferenceLimitExceededException;
import seraphim.dev.praprabot.common.exception.PreferencesClosedException;
import seraphim.dev.praprabot.common.time.EventTimeline;
import seraphim.dev.praprabot.event.EventService;
import seraphim.dev.praprabot.event.EventStatus;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.registration.ParticipantView;
import seraphim.dev.praprabot.registration.RegistrationService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PreferenceServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T19:00:00Z");
    private static final Instant START = NOW.minus(Duration.ofHours(1));

    @Mock
    private EventService eventService;
    @Mock
    private EventParticipantRepository participants;
    @Mock
    private PreferenceRepository preferences;
    @Mock
    private RegistrationService registrationService;

    private PreferenceService service;
    private GameEvent event;
    private Participant participant;
    private EventParticipant registration;

    @BeforeEach
    void setUp() {
        GameProperties properties = new GameProperties();
        properties.setMaxPositivePreferences(3);
        properties.setMaxNegativePreferences(3);
        service = new PreferenceService(eventService, participants, preferences, registrationService,
                properties, Clock.fixed(NOW, ZoneOffset.UTC));

        event = event(10L, START);
        participant = participant(1L);
        registration = new EventParticipant(event, participant, START);
    }

    @Test
    void replacesPreferencesAtomically() {
        stubActiveParticipant();
        when(participants.findParticipantIdsByEventIdAndStatus(10L, ParticipantStatus.REGISTERED))
                .thenReturn(List.of(1L, 2L, 3L));

        PreferenceSummary summary = service.replacePreferences(participant, Set.of(2L), Set.of(3L));

        assertThat(summary.positiveTargets()).containsExactly(2L);
        assertThat(summary.negativeTargets()).containsExactly(3L);
        verify(preferences).deleteAllForParticipant(10L, 1L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Preference>> captor = ArgumentCaptor.forClass(List.class);
        verify(preferences).saveAll(captor.capture());
        assertThat(captor.getValue())
                .extracting(Preference::getTargetParticipantId, Preference::getValue)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(2L, PreferenceValue.POSITIVE),
                        org.assertj.core.groups.Tuple.tuple(3L, PreferenceValue.NEGATIVE));
        assertThat(registration.hasSubmittedPreferences()).isTrue();
    }

    @Test
    void enforcesPositivePreferenceLimit() {
        stubActiveParticipant();

        assertThatThrownBy(() -> service.replacePreferences(participant, Set.of(2L, 3L, 4L, 5L), Set.of()))
                .isInstanceOf(PreferenceLimitExceededException.class)
                .hasMessageContaining("положительных");
        verifyNoInteractions(preferences);
    }

    @Test
    void enforcesNegativePreferenceLimit() {
        stubActiveParticipant();

        assertThatThrownBy(() -> service.replacePreferences(participant, Set.of(), Set.of(2L, 3L, 4L, 5L)))
                .isInstanceOf(PreferenceLimitExceededException.class)
                .hasMessageContaining("отрицательных");
        verifyNoInteractions(preferences);
    }

    @Test
    void forbidsChoosingYourself() {
        stubActiveParticipant();

        assertThatThrownBy(() -> service.replacePreferences(participant, Set.of(1L), Set.of()))
                .isInstanceOf(InvalidPreferenceException.class)
                .hasMessageContaining("самого себя");
        verifyNoInteractions(preferences);
    }

    @Test
    void forbidsOverlappingPreferences() {
        stubActiveParticipant();

        assertThatThrownBy(() -> service.replacePreferences(participant, Set.of(2L), Set.of(2L)))
                .isInstanceOf(InvalidPreferenceException.class)
                .hasMessageContaining("одновременно");
        verifyNoInteractions(preferences);
    }

    @Test
    void forbidsChoosingUnregisteredParticipant() {
        stubActiveParticipant();
        when(participants.findParticipantIdsByEventIdAndStatus(10L, ParticipantStatus.REGISTERED))
                .thenReturn(List.of(1L, 2L));

        assertThatThrownBy(() -> service.replacePreferences(participant, Set.of(99L), Set.of()))
                .isInstanceOf(InvalidPreferenceException.class)
                .hasMessageContaining("зарегистрированных");
        verifyNoInteractions(preferences);
    }

    @Test
    void rejectsChangesAfterPreferencesDeadline() {
        GameEvent confirmationEvent = event(11L, NOW.minus(Duration.ofHours(25)));
        when(eventService.findPreferencesEvent()).thenReturn(Optional.of(confirmationEvent));

        assertThatThrownBy(() -> service.replacePreferences(participant, Set.of(2L), Set.of()))
                .isInstanceOf(PreferencesClosedException.class);
        verifyNoInteractions(preferences);
    }

    @Test
    void rejectsChangesForParticipantWithoutRegisteredStatus() {
        registration.markMatched(START);
        when(eventService.findPreferencesEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(registration));

        assertThatThrownBy(() -> service.replacePreferences(participant, Set.of(2L), Set.of()))
                .isInstanceOf(PreferencesClosedException.class);
        verifyNoInteractions(preferences);
    }

    @Test
    void allowsClearingAllPreferences() {
        stubActiveParticipant();

        PreferenceSummary summary = service.replacePreferences(participant, null, null);

        assertThat(summary.positiveCount()).isZero();
        assertThat(summary.negativeCount()).isZero();
        verify(preferences).deleteAllForParticipant(10L, 1L);
        verify(preferences).saveAll(any());
    }

    @Test
    void readsStoredPreferences() {
        when(preferences.findByEventIdAndParticipantId(10L, 1L)).thenReturn(List.of(
                new Preference(10L, 1L, 2L, PreferenceValue.POSITIVE, NOW),
                new Preference(10L, 1L, 3L, PreferenceValue.NEGATIVE, NOW)));

        PreferenceSummary summary = service.getPreferences(event, participant);

        assertThat(summary.positiveTargets()).containsExactly(2L);
        assertThat(summary.negativeTargets()).containsExactly(3L);
    }

    @Test
    void candidateListExcludesCurrentParticipant() {
        when(registrationService.listParticipants(event)).thenReturn(List.of(
                new ParticipantView(1L, "First Last", null),
                new ParticipantView(2L, "Second Last", null)));

        List<ParticipantView> candidates = service.listCandidates(event, participant);

        assertThat(candidates).extracting(ParticipantView::participantId).containsExactly(2L);
        verify(participants, never()).findByEventIdAndParticipantId(any(), any());
    }

    private void stubActiveParticipant() {
        when(eventService.findPreferencesEvent()).thenReturn(Optional.of(event));
        when(participants.findByEventIdAndParticipantId(10L, 1L)).thenReturn(Optional.of(registration));
    }

    private static GameEvent event(long id, Instant startAt) {
        GameEvent event = GameEvent.schedule(EventTimeline.startingAt(startAt), "UTC", EventStatus.ACTIVE, NOW);
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }

    private static Participant participant(long id) {
        Participant participant = new Participant("Last", "First", null, null, "contact", false, null, null, NOW);
        ReflectionTestUtils.setField(participant, "id", id);
        return participant;
    }
}
