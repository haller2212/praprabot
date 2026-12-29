-- Атомарный захват задач outbox несколькими экземплярами приложения.
ALTER TABLE outbox_messages
    ADD COLUMN claim_token VARCHAR(36),
    ADD COLUMN lease_until TIMESTAMPTZ;

CREATE INDEX idx_outbox_processing_lease
    ON outbox_messages (lease_until)
    WHERE status = 'PROCESSING';
