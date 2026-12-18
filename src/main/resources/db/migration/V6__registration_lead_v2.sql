-- ТЗ v2.0: регистрация открывается в пятницу за неделю до старта (172 часа).
UPDATE events
SET registration_open_at = start_at - INTERVAL '172 hours'
WHERE registration_open_at <> start_at - INTERVAL '172 hours';

ALTER TABLE events DROP CONSTRAINT IF EXISTS ck_events_registration_lead;
ALTER TABLE events
    ADD CONSTRAINT ck_events_registration_lead
        CHECK (registration_open_at = start_at - INTERVAL '172 hours');
