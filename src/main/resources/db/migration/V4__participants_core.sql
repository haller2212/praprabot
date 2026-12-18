-- v2.0: регистрации, предпочтения, пары и подтверждения привязываются
-- к реальным участникам, а не к Telegram-аккаунтам.

DROP TABLE IF EXISTS pair_restrictions CASCADE;
DROP TABLE IF EXISTS pair_confirmations CASCADE;
DROP TABLE IF EXISTS pairs CASCADE;
DROP TABLE IF EXISTS preferences CASCADE;
DROP TABLE IF EXISTS event_participants CASCADE;

CREATE TABLE event_participants (
    id                        BIGSERIAL PRIMARY KEY,
    event_id                  BIGINT      NOT NULL REFERENCES events (id),
    participant_id            BIGINT      NOT NULL REFERENCES participants (id),
    status                    VARCHAR(32) NOT NULL,
    temporary_priority        INTEGER     NOT NULL DEFAULT 0,
    preferences_submitted_at  TIMESTAMPTZ,
    created_at                TIMESTAMPTZ NOT NULL,
    updated_at                TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_event_participants UNIQUE (event_id, participant_id),
    CONSTRAINT ck_event_participants_temp_priority CHECK (temporary_priority >= 0)
);

CREATE INDEX idx_event_participants_event_status ON event_participants (event_id, status);

CREATE TABLE preferences (
    id                     BIGSERIAL PRIMARY KEY,
    event_id               BIGINT      NOT NULL REFERENCES events (id),
    participant_id         BIGINT      NOT NULL REFERENCES participants (id),
    target_participant_id  BIGINT      NOT NULL REFERENCES participants (id),
    preference_value       VARCHAR(16) NOT NULL,
    created_at             TIMESTAMPTZ NOT NULL,
    updated_at             TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_preferences UNIQUE (event_id, participant_id, target_participant_id),
    CONSTRAINT ck_preferences_not_self CHECK (participant_id <> target_participant_id)
);

CREATE INDEX idx_preferences_event ON preferences (event_id);

CREATE TABLE pairs (
    id                 BIGSERIAL PRIMARY KEY,
    event_id           BIGINT      NOT NULL REFERENCES events (id),
    participant1_id    BIGINT      NOT NULL REFERENCES participants (id),
    participant2_id    BIGINT      NOT NULL REFERENCES participants (id),
    status             VARCHAR(32) NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    confirmed_at       TIMESTAMPTZ,
    dissolved_at       TIMESTAMPTZ,
    dissolution_reason VARCHAR(32),
    CONSTRAINT ck_pairs_order CHECK (participant1_id < participant2_id),
    CONSTRAINT uq_pairs_event_participants UNIQUE (event_id, participant1_id, participant2_id)
);

CREATE UNIQUE INDEX uq_pairs_active_participant1 ON pairs (event_id, participant1_id)
    WHERE status IN ('PENDING', 'CONFIRMED');
CREATE UNIQUE INDEX uq_pairs_active_participant2 ON pairs (event_id, participant2_id)
    WHERE status IN ('PENDING', 'CONFIRMED');
CREATE INDEX idx_pairs_event_status ON pairs (event_id, status);

CREATE TABLE pair_confirmations (
    id             BIGSERIAL PRIMARY KEY,
    pair_id        BIGINT      NOT NULL REFERENCES pairs (id),
    participant_id BIGINT      NOT NULL REFERENCES participants (id),
    status         VARCHAR(16) NOT NULL,
    responded_at   TIMESTAMPTZ,
    CONSTRAINT uq_pair_confirmations UNIQUE (pair_id, participant_id)
);
