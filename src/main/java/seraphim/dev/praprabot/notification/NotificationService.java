package seraphim.dev.praprabot.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.participant.Participant;
import seraphim.dev.praprabot.participant.ParticipantRepository;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.telegram.InlineKeyboardButton;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.user.User;

import java.util.List;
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
