package seraphim.dev.praprabot.participant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.notification.MessageService;
import seraphim.dev.praprabot.region.Region;
import seraphim.dev.praprabot.region.RegionService;
import seraphim.dev.praprabot.telegram.BotSession;
import seraphim.dev.praprabot.telegram.BotSessionRepository;
import seraphim.dev.praprabot.telegram.InlineKeyboardButton;
import seraphim.dev.praprabot.telegram.InlineKeyboardMarkup;
import seraphim.dev.praprabot.telegram.TelegramApi;
import seraphim.dev.praprabot.user.User;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Мастер первичного ввода участника: ФИО, регион, контакт, межрегиональное
 * согласие, проверка дублей по ФИО.
 */
@Component
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class ParticipantWizard {

    private static final String CONTEXT = "PARTICIPANT_ADD";
    private static final String STEP_ROLE = "ROLE";
    private static final String STEP_LAST_NAME = "LAST_NAME";
    private static final String STEP_FIRST_NAME = "FIRST_NAME";
    private static final String STEP_MIDDLE_NAME = "MIDDLE_NAME";
    private static final String STEP_REGION = "REGION";
    private static final String STEP_CONTACT = "CONTACT";
    private static final String STEP_CROSS_REGION = "CROSS_REGION";
    private static final String STEP_DUPLICATE = "DUPLICATE";
    private static final String STEP_DISTINGUISH = "DISTINGUISH";

    private final BotSessionRepository sessions;
    private final ObjectMapper objectMapper;
    private final TelegramApi api;
    private final MessageService messages;
    private final ParticipantService participants;
    private final RegionService regions;
    private final ParticipantRepository participantRepository;
    private final Clock clock;

    public boolean isActive(User user) {
        return sessions.findById(user.getId())
                .map(session -> CONTEXT.equals(session.getContext()))
                .orElse(false);
    }

    public void cancel(User user) {
        sessions.deleteByUserId(user.getId());
    }

    public Optional<Long> startAdd(User user, long chatId) {
        ParticipantDraft draft = new ParticipantDraft();
        draft.setSelf(false);
        save(user, STEP_ROLE, draft);
        send(chatId, messages.get("wizard.role"), keyboard(
                new InlineKeyboardButton(messages.get("wizard.button.self"), "wizard_self"),
                new InlineKeyboardButton(messages.get("wizard.button.other"), "wizard_other"),
                new InlineKeyboardButton(messages.get("wizard.cancel"), "wizard_cancel")));
        return Optional.empty();
    }

    public Optional<Long> handleText(User user, long chatId, String text) {
        Optional<BotSession> session = sessions.findById(user.getId());
        if (session.isEmpty() || !CONTEXT.equals(session.get().getContext())) {
            return Optional.empty();
        }
        BotSession current = session.get();
        ParticipantDraft draft = readDraft(current);
        String step = current.getStep();
        String value = text == null ? "" : text.trim();

        switch (step) {
            case STEP_LAST_NAME -> {
                if (!valid(value, 128)) {
                    return invalid(chatId);
                }
                draft.setLastName(value);
                save(user, STEP_FIRST_NAME, draft);
                send(chatId, messages.get("wizard.first_name"), cancelKeyboard());
            }
            case STEP_FIRST_NAME -> {
                if (!valid(value, 128)) {
                    return invalid(chatId);
                }
                draft.setFirstName(value);
                save(user, STEP_MIDDLE_NAME, draft);
                send(chatId, messages.get("wizard.middle_name"), keyboard(
                        new InlineKeyboardButton(messages.get("wizard.skip"), "wizard_skip_middle"),
                        new InlineKeyboardButton(messages.get("wizard.cancel"), "wizard_cancel")));
            }
            case STEP_MIDDLE_NAME -> {
                if (!valid(value, 128)) {
                    return invalid(chatId);
                }
                draft.setMiddleName(value);
                save(user, STEP_REGION, draft);
                return askRegion(chatId, draft);
            }
            case STEP_CONTACT -> {
                if (!valid(value, 1000)) {
                    return invalid(chatId);
                }
                draft.setContact(value);
                save(user, STEP_CROSS_REGION, draft);
                sendCrossRegion(chatId);
            }
            case STEP_DISTINGUISH -> {
                if (!valid(value, 255)) {
                    return invalid(chatId);
                }
                draft.setDistinguishingNote(value);
                return create(user, chatId, draft);
            }
            default -> {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    public Optional<Long> handleCallback(User user, long chatId, String data) {
        Optional<BotSession> session = sessions.findById(user.getId());
        if (session.isEmpty() || !CONTEXT.equals(session.get().getContext())) {
            return Optional.empty();
        }
        BotSession current = session.get();
        ParticipantDraft draft = readDraft(current);

        if (data.equals("wizard_self") || data.equals("wizard_other")) {
            draft.setSelf(data.equals("wizard_self"));
            save(user, STEP_LAST_NAME, draft);
            send(chatId, messages.get("wizard.last_name"), cancelKeyboard());
            return Optional.empty();
        }
        if (data.equals("wizard_skip_middle")) {
            draft.setMiddleName(null);
            save(user, STEP_REGION, draft);
            return askRegion(chatId, draft);
        }
        if (data.startsWith("wizard_region:")) {
            long regionId = parseId(data);
            Optional<Region> region = regions.findActive(regionId);
            if (region.isEmpty()) {
                return invalid(chatId);
            }
            draft.setRegionId(regionId);
            save(user, STEP_CONTACT, draft);
            send(chatId, messages.get("wizard.contact"), cancelKeyboard());
            return Optional.empty();
        }
        if (data.startsWith("wizard_cross:")) {
            draft.setCrossRegionConsent(data.endsWith("yes"));
            return checkDuplicates(user, chatId, draft);
        }
        if (data.startsWith("wizard_same:")) {
            long existingId = parseId(data);
            Participant existing = participantRepository.findByIdAndDeletedAtIsNull(existingId).orElse(null);
            if (existing == null) {
                cancel(user);
                send(chatId, messages.get("bot.error"), null);
                return Optional.empty();
            }
            if (participants.hasActiveRegistrations(existing)) {
                cancel(user);
                send(chatId, messages.get("wizard.busy", existing.fullName()), null);
                return Optional.empty();
            }
            Participant reassigned = participants.reassignRepresentative(existing, user, draft.isSelf());
            cancel(user);
            send(chatId, messages.get("wizard.reassigned", reassigned.fullName()),
                    singleButton(messages.get("wizard.open"), "p_menu:" + reassigned.getId()));
            return Optional.of(reassigned.getId());
        }
        if (data.equals("wizard_other_person")) {
            save(user, STEP_DISTINGUISH, draft);
            send(chatId, messages.get("wizard.distinguish"), cancelKeyboard());
            return Optional.empty();
        }
        return Optional.empty();
    }

    private Optional<Long> askRegion(long chatId, ParticipantDraft draft) {
        List<Region> active = regions.activeRegions();
        if (active.isEmpty()) {
            send(chatId, messages.get("wizard.no_regions"), null);
            return Optional.empty();
        }
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        for (int i = 0; i < active.size(); i += 2) {
            List<InlineKeyboardButton> row = new ArrayList<>();
            row.add(new InlineKeyboardButton(active.get(i).getName(), "wizard_region:" + active.get(i).getId()));
            if (i + 1 < active.size()) {
                row.add(new InlineKeyboardButton(active.get(i + 1).getName(),
                        "wizard_region:" + active.get(i + 1).getId()));
            }
            rows.add(row);
        }
        rows.add(List.of(new InlineKeyboardButton(messages.get("wizard.cancel"), "wizard_cancel")));
        send(chatId, messages.get("wizard.region"), InlineKeyboardMarkup.of(rows));
        return Optional.empty();
    }

    private void sendCrossRegion(long chatId) {
        send(chatId, messages.get("wizard.cross_region"), keyboard(
                new InlineKeyboardButton(messages.get("wizard.yes"), "wizard_cross:yes"),
                new InlineKeyboardButton(messages.get("wizard.no"), "wizard_cross:no"),
                new InlineKeyboardButton(messages.get("wizard.cancel"), "wizard_cancel")));
    }

    private Optional<Long> checkDuplicates(User user, long chatId, ParticipantDraft draft) {
        List<Participant> candidates = participants.duplicateCandidates(
                draft.getLastName(), draft.getFirstName());
        if (!candidates.isEmpty()) {
            Participant existing = candidates.getFirst();
            draft.setDuplicateOfParticipantId(existing.getId());
            save(user, STEP_DUPLICATE, draft);
            send(chatId, messages.get("wizard.duplicate", existing.fullName()), keyboard(
                    new InlineKeyboardButton(messages.get("wizard.same"), "wizard_same:" + existing.getId()),
                    new InlineKeyboardButton(messages.get("wizard.other_person"), "wizard_other_person"),
                    new InlineKeyboardButton(messages.get("wizard.cancel"), "wizard_cancel")));
            return Optional.empty();
        }
        return create(user, chatId, draft);
    }

    private Optional<Long> create(User user, long chatId, ParticipantDraft draft) {
        Region region = regions.findActive(draft.getRegionId() == null ? -1 : draft.getRegionId()).orElse(null);
        if (region == null) {
            return invalid(chatId);
        }
        Participant created = participants.create(
                user,
                draft.isSelf(),
                draft.getLastName(),
                draft.getFirstName(),
                draft.getMiddleName(),
                region,
                draft.getContact(),
                draft.isCrossRegionConsent(),
                draft.getDistinguishingNote());
        cancel(user);
        send(chatId, messages.get("wizard.added", created.fullName()), keyboard(
                new InlineKeyboardButton(messages.get("wizard.open"), "p_menu:" + created.getId()),
                new InlineKeyboardButton(messages.get("button.back"), "participants_list")));
        return Optional.of(created.getId());
    }

    private Optional<Long> invalid(long chatId) {
        send(chatId, messages.get("wizard.invalid"), null);
        return Optional.empty();
    }

    private void save(User user, String step, ParticipantDraft draft) {
        try {
            sessions.save(new BotSession(user.getId(), CONTEXT, step,
                    objectMapper.writeValueAsString(draft), clock.instant()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сохранить черновик участника", e);
        }
    }

    private ParticipantDraft readDraft(BotSession session) {
        if (session.getPayload() == null || session.getPayload().isBlank()) {
            return new ParticipantDraft();
        }
        try {
            return objectMapper.readValue(session.getPayload(), ParticipantDraft.class);
        } catch (JsonProcessingException e) {
            return new ParticipantDraft();
        }
    }

    private void send(long chatId, String text, InlineKeyboardMarkup keyboard) {
        api.sendMessage(chatId, text, keyboard);
    }

    private static InlineKeyboardMarkup keyboard(InlineKeyboardButton... buttons) {
        return InlineKeyboardMarkup.of(List.of(List.of(buttons)));
    }

    private static InlineKeyboardMarkup singleButton(String text, String data) {
        return keyboard(new InlineKeyboardButton(text, data));
    }

    private static InlineKeyboardMarkup cancelKeyboard() {
        return singleButton("Отмена", "wizard_cancel");
    }

    private static boolean valid(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength;
    }

    private static long parseId(String data) {
        return Long.parseLong(data.substring(data.indexOf(':') + 1));
    }
}
