package seraphim.dev.praprabot.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.listing.EventListEntry;
import seraphim.dev.praprabot.listing.EventListVersion;
import seraphim.dev.praprabot.listing.ListService;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.pair.PairConfirmation;
import seraphim.dev.praprabot.pair.PairConfirmationRepository;
import seraphim.dev.praprabot.pair.PairRepository;
import seraphim.dev.praprabot.pair.PairStatus;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.telegram.InlineKeyboardButton;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.user.User;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Уведомления реальным участникам. Сообщение получает Telegram-аккаунт
 * самого участника либо его представитель с пометкой адресата.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final List<ParticipantStatus> EVENT_PARTICIPANTS = List.of(
            ParticipantStatus.REGISTERED,
            ParticipantStatus.MATCHED,
            ParticipantStatus.CONFIRMED);

    private final OutboxService outbox;
    private final MessageService messages;
    private final TelegramProperties telegramProperties;
    private final ParticipantRepository participants;
    private final EventParticipantRepository eventParticipants;
    private final PairRepository pairs;
    private final PairConfirmationRepository confirmations;
    private final ListService listService;

    public void pairAssigned(Pair pair, Participant first, Participant second) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        send(first, messages.get("notify.pair_assigned", second.fullName()),
                confirmationKeyboard(pair.getId(), first.getId()),
                "pair:" + pair.getId() + ":assigned:" + first.getId());
        send(second, messages.get("notify.pair_assigned", first.fullName()),
                confirmationKeyboard(pair.getId(), second.getId()),
                "pair:" + pair.getId() + ":assigned:" + second.getId());
    }

    public void pairConfirmed(Pair pair) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        for (long participantId : List.of(pair.getParticipant1Id(), pair.getParticipant2Id())) {
            participants.findById(participantId).ifPresent(participant -> {
                Participant partner = participants.findById(pair.partnerOf(participantId)).orElse(null);
                String partnerName = partner != null ? partner.fullName() : "участник";
                String partnerContact = partner != null ? partner.getContact() : "";
                send(participant,
                        messages.get("notify.pair_confirmed", partnerName, partnerContact),
                        null, "pair:" + pair.getId() + ":confirmed:" + participantId);
            });
        }
    }

    /**
     * Нейтральное сообщение второй стороне: имя отказавшегося не раскрывается.
     */
    public void pairDeclined(Pair pair, long decliningParticipantId) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        long partnerId = pair.partnerOf(decliningParticipantId);
        participants.findById(partnerId).ifPresent(partner ->
                send(partner, messages.get("notify.pair_declined"), null,
                        "pair:" + pair.getId() + ":declined:" + partnerId));
    }

    public void eventStarted(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        List<EventParticipant> active = eventParticipants.findWithParticipantByEventIdAndStatusIn(
                event.getId(), EVENT_PARTICIPANTS);
        if (active.isEmpty()) {
            return;
        }
        String names = active.stream()
                .map(registration -> registration.getParticipant().fullName())
                .collect(Collectors.joining("\n"));
        String text = messages.get("notify.event_started", names);
        for (EventParticipant registration : active) {
            Participant participant = registration.getParticipant();
            send(participant, text, null,
                    "event:" + event.getId() + ":started:" + participant.getId());
        }
    }

    public void eventCancelled(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        List<EventParticipant> active = eventParticipants.findWithParticipantByEventIdAndStatusIn(
                event.getId(), EVENT_PARTICIPANTS);
        for (EventParticipant registration : active) {
            Participant participant = registration.getParticipant();
            send(participant, "Событие отменено администратором.", null,
                    "event:" + event.getId() + ":cancelled:" + participant.getId());
        }
    }

    /**
     * Рассылает каждому участнику его персональный нумерованный список.
     */
    public void personalLists(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        Optional<EventListVersion> latest = listService.latest(event.getId());
        if (latest.isEmpty()) {
            return;
        }
        EventListVersion version = latest.get();
        List<EventListEntry> entries = listService.entries(version.getId());
        Map<Long, List<EventListEntry>> byViewer = entries.stream()
                .collect(Collectors.groupingBy(EventListEntry::getViewerParticipantId,
                        LinkedHashMap::new, Collectors.toList()));
        Map<Long, String> names = participants.findAllById(
                        entries.stream().map(EventListEntry::getParticipantId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(Participant::getId, Participant::fullName));
        for (Map.Entry<Long, List<EventListEntry>> viewerEntry : byViewer.entrySet()) {
            Participant viewer = participants.findById(viewerEntry.getKey()).orElse(null);
            if (viewer == null) {
                continue;
            }
            String lines = viewerEntry.getValue().stream()
                    .map(entry -> entry.getNumber() + ". " + names.getOrDefault(entry.getParticipantId(), "участник"))
                    .collect(Collectors.joining("\n"));
            send(viewer, messages.get("notify.personal_list", version.getVersion(), lines),
                    InlineKeyboardMarkup.of(List.of(List.of(
                            new InlineKeyboardButton(messages.get("button.preferences"),
                                    "p_prefs:" + viewer.getId())))),
                    "event:" + event.getId() + ":list:" + version.getVersion() + ":" + viewer.getId());
        }
    }

    /**
     * Напоминание участникам, которые согласились и ждут ответа второй стороны.
     */
    public void reminderWaiting(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        for (Pair pair : pairs.findByEventIdAndStatusIn(event.getId(), List.of(PairStatus.PENDING))) {
            List<PairConfirmation> responses = confirmations.findByPairId(pair.getId());
            for (PairConfirmation response : responses) {
                boolean partnerWaiting = responses.stream()
                        .filter(other -> !other.getParticipantId().equals(response.getParticipantId()))
                        .anyMatch(PairConfirmation::isPending);
                if (!response.isAccepted() || !partnerWaiting) {
                    continue;
                }
                participants.findById(response.getParticipantId()).ifPresent(participant ->
                        send(participant, messages.get("notify.reminder_waiting"),
                                InlineKeyboardMarkup.of(List.of(List.of(
                                        new InlineKeyboardButton(
                                                messages.get("notify.reminder_wait_decline"),
                                                "decline:" + pair.getId() + ":" + participant.getId())))),
                                "event:" + event.getId() + ":reminder:" + participant.getId()));
            }
        }
    }

    public void weekReminder(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        for (Pair pair : pairs.findByEventIdAndStatusIn(event.getId(), List.of(PairStatus.CONFIRMED))) {
            for (long participantId : List.of(pair.getParticipant1Id(), pair.getParticipant2Id())) {
                participants.findById(participantId).ifPresent(participant ->
                        send(participant, messages.get("notify.week_reminder"), null,
                                "event:" + event.getId() + ":week:" + participantId));
            }
        }
    }

    public void feedback(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        List<EventParticipant> active = eventParticipants.findWithParticipantByEventIdAndStatusIn(
                event.getId(), List.of(ParticipantStatus.REGISTERED, ParticipantStatus.MATCHED,
                        ParticipantStatus.CONFIRMED, ParticipantStatus.WITHOUT_PAIR));
        for (EventParticipant registration : active) {
            Participant participant = registration.getParticipant();
            send(participant, messages.get("notify.feedback"),
                    InlineKeyboardMarkup.of(List.of(List.of(
                            new InlineKeyboardButton(messages.get("button.feedback"), "review_start")))),
                    "event:" + event.getId() + ":feedback:" + participant.getId());
        }
    }

    public void warn(Participant participant, String text) {
        send(participant, messages.get("notify.admin_warning", text), null, null);
    }

    public void pairAdminCancelled(Pair pair) {
        for (long participantId : List.of(pair.getParticipant1Id(), pair.getParticipant2Id())) {
            participants.findById(participantId).ifPresent(participant ->
                    send(participant, messages.get("bot.pair_admin_cancelled"), null,
                            "pair:" + pair.getId() + ":admin_cancel:" + participantId));
        }
    }

    private void send(Participant participant, String text, InlineKeyboardMarkup keyboard, String dedupKey) {
        User recipient = participant.getTelegramAccount() != null
                ? participant.getTelegramAccount()
                : participant.getRepresentative();
        if (recipient == null) {
            return;
        }
        String fullText = participant.getTelegramAccount() != null
                ? text
                : "Для " + participant.getFirstName()
                + " (через " + recipient.getFirstName() + "):\n\n" + text;
        outbox.enqueue(recipient.getTelegramId(), "NOTIFICATION", fullText, keyboard, dedupKey);
    }

    private InlineKeyboardMarkup confirmationKeyboard(long pairId, long participantId) {
        return InlineKeyboardMarkup.of(List.of(List.of(
                new InlineKeyboardButton(messages.get("button.confirm"),
                        "confirm:" + pairId + ":" + participantId),
                new InlineKeyboardButton(messages.get("button.decline"),
                        "decline:" + pairId + ":" + participantId))));
    }
}
