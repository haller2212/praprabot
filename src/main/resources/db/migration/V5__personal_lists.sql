-- Персональные нумерованные списки: для каждой пары «наблюдатель — видимый участник».
ALTER TABLE event_list_entries
    ADD COLUMN viewer_participant_id BIGINT REFERENCES participants (id);

ALTER TABLE event_list_entries DROP CONSTRAINT IF EXISTS uq_event_list_entries_number;
ALTER TABLE event_list_entries DROP CONSTRAINT IF EXISTS uq_event_list_entries_participant;

ALTER TABLE event_list_entries ALTER COLUMN viewer_participant_id SET NOT NULL;

ALTER TABLE event_list_entries
    ADD CONSTRAINT uq_event_list_entries_viewer_number
        UNIQUE (list_version_id, viewer_participant_id, number);
ALTER TABLE event_list_entries
    ADD CONSTRAINT uq_event_list_entries_viewer_target
        UNIQUE (list_version_id, viewer_participant_id, participant_id);
