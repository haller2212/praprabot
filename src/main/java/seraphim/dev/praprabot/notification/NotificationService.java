package seraphim.dev.praprabot.notification;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import seraphim.dev.praprabot.common.config.TelegramProperties;
import seraphim.dev.praprabot.event.GameEvent;
import seraphim.dev.praprabot.pair.Pair;
import seraphim.dev.praprabot.registration.EventParticipant;
import seraphim.dev.praprabot.registration.EventParticipantRepository;
import seraphim.dev.praprabot.registration.ParticipantStatus;
import seraphim.dev.praprabot.telegram.InlineKeyboardButton;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.user.User;
import seraphim.dev.praprabot.user.UserRepository;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Формирует пользовательские уведомления и кладёт их в outbox.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final List<ParticipantStatus> EVENT_PARTICIPANTS = List.of(
            ParticipantStatus.REGISTERED,
            ParticipantStatus.MATCHED,
            ParticipantStatus.CONFIRMED);

    private static final List<ParticipantStatus> CANCELLATION_RECIPIENTS = List.of(
            ParticipantStatus.REGISTERED,
            ParticipantStatus.MATCHED,
            ParticipantStatus.CONFIRMED,
            ParticipantStatus.WITHOUT_PAIR);

    private final OutboxService outbox;
    private final MessageService messages;
    private final TelegramProperties telegramProperties;
    private final UserRepository users;
    private final EventParticipantRepository participants;

    public void pairAssigned(Pair pair, User first, User second) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        InlineKeyboardMarkup keyboard = confirmationKeyboard(pair.getId());
        outbox.enqueue(first.getTelegramId(), "PAIR_ASSIGNED",
                messages.get("notify.pair_assigned", second.displayName()),
                keyboard, "pair:" + pair.getId() + ":assigned:" + first.getId());
        outbox.enqueue(second.getTelegramId(), "PAIR_ASSIGNED",
                messages.get("notify.pair_assigned", first.displayName()),
                keyboard, "pair:" + pair.getId() + ":assigned:" + second.getId());
    }

    public void pairConfirmed(Pair pair) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        for (long userId : List.of(pair.getUser1Id(), pair.getUser2Id())) {
            users.findById(userId).ifPresent(user -> {
                String partnerName = users.findById(pair.partnerOf(userId))
                        .map(User::displayName)
                        .orElse("партнёр");
                outbox.enqueue(user.getTelegramId(), "PAIR_CONFIRMED",
                        messages.get("notify.pair_confirmed", partnerName),
                        null, "pair:" + pair.getId() + ":confirmed:" + userId);
            });
        }
    }

    public void pairDeclined(Pair pair, long decliningUserId) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        long partnerId = pair.partnerOf(decliningUserId);
        users.findById(partnerId).ifPresent(partner -> {
            String decliningName = users.findById(decliningUserId)
                    .map(User::displayName)
                    .orElse("Участник");
            outbox.enqueue(partner.getTelegramId(), "PAIR_DECLINED",
                    messages.get("notify.pair_declined", decliningName),
                    null, "pair:" + pair.getId() + ":declined:" + partnerId);
        });
    }

    /**
     * Рассылка списка участников в начале события. Дубликаты исключаются
     * dedup-ключом на событие и участника.
     */
    public void eventStarted(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        List<EventParticipant> active = participants.findWithUserByEventIdAndStatusIn(
                event.getId(), EVENT_PARTICIPANTS);
        if (active.isEmpty()) {
            return;
        }
        String names = active.stream()
                .map(participant -> participant.getUser().displayName())
                .collect(Collectors.joining("\n"));
        String text = messages.get("notify.event_started", names);
        for (EventParticipant participant : active) {
            User user = participant.getUser();
            outbox.enqueue(user.getTelegramId(), "EVENT_STARTED", text, null,
                    "event:" + event.getId() + ":started:" + user.getId());
        }
    }

    /**
     * Уведомление об аварийной отмене события. Участники, оставшиеся без пары,
     * тоже должны получить сообщение об отмене.
     */
    public void eventCancelled(GameEvent event) {
        if (!telegramProperties.isEnabled()) {
            return;
        }
        List<EventParticipant> active = participants.findWithUserByEventIdAndStatusIn(
                event.getId(), CANCELLATION_RECIPIENTS);
        for (EventParticipant participant : active) {
            User user = participant.getUser();
            outbox.enqueue(user.getTelegramId(), "EVENT_CANCELLED",
                    "Событие отменено администратором.", null,
                    "event:" + event.getId() + ":cancelled:" + user.getId());
        }
    }

    private InlineKeyboardMarkup confirmationKeyboard(long pairId) {
        return InlineKeyboardMarkup.of(List.of(List.of(
                new InlineKeyboardButton(messages.get("button.confirm"), "confirm:" + pairId),
                new InlineKeyboardButton(messages.get("button.decline"), "decline:" + pairId))));
    }
}
