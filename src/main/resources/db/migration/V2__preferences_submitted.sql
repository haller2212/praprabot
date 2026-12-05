-- v1.1: отметка о том, что участник сохранил предпочтения.
-- Нужна для конфигурируемого досрочного запуска первичного подбора.
ALTER TABLE event_participants
    ADD COLUMN preferences_submitted_at TIMESTAMPTZ;
