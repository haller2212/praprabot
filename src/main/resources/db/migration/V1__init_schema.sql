-- Схема БД v1.0 «Тайная дружба».
-- Время хранится в timestamptz (UTC); расчёты в приложении ведутся в Instant.

CREATE TABLE users (
    id          BIGSERIAL PRIMARY KEY,
    telegram_id BIGINT       NOT NULL,
    username    VARCHAR(64),
    first_name  VARCHAR(255),
    last_name   VARCHAR(255),
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_users_telegram_id UNIQUE (telegram_id)
);

CREATE TABLE events (
    id                   BIGSERIAL PRIMARY KEY,
    start_at             TIMESTAMPTZ NOT NULL,
    end_at               TIMESTAMPTZ NOT NULL,
    registration_open_at TIMESTAMPTZ NOT NULL,
    status               VARCHAR(32) NOT NULL,
    timezone             VARCHAR(64) NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL,
    updated_at           TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_events_start_at UNIQUE (start_at),
    CONSTRAINT ck_events_duration CHECK (end_at = start_at + INTERVAL '14 days'),
    CONSTRAINT ck_events_registration_lead CHECK (registration_open_at = start_at - INTERVAL '72 hours')
);

CREATE TABLE event_participants (
    id              BIGSERIAL PRIMARY KEY,
    event_id        BIGINT      NOT NULL REFERENCES events (id),
    user_id         BIGINT      NOT NULL REFERENCES users (id),
    status          VARCHAR(32) NOT NULL,
    priority        BOOLEAN     NOT NULL DEFAULT FALSE,
    priority_source VARCHAR(32),
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_event_participants UNIQUE (event_id, user_id)
);

CREATE INDEX idx_event_participants_event_status ON event_participants (event_id, status);

CREATE TABLE preferences (
    id               BIGSERIAL PRIMARY KEY,
    event_id         BIGINT      NOT NULL REFERENCES events (id),
    user_id          BIGINT      NOT NULL REFERENCES users (id),
    target_user_id   BIGINT      NOT NULL REFERENCES users (id),
    preference_value VARCHAR(16) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    updated_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_preferences UNIQUE (event_id, user_id, target_user_id),
    CONSTRAINT ck_preferences_not_self CHECK (user_id <> target_user_id)
);

CREATE INDEX idx_preferences_event ON preferences (event_id);

CREATE TABLE pairs (
    id                 BIGSERIAL PRIMARY KEY,
    event_id           BIGINT      NOT NULL REFERENCES events (id),
    user1_id           BIGINT      NOT NULL REFERENCES users (id),
    user2_id           BIGINT      NOT NULL REFERENCES users (id),
    status             VARCHAR(32) NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    confirmed_at       TIMESTAMPTZ,
    dissolved_at       TIMESTAMPTZ,
    dissolution_reason VARCHAR(32),
    CONSTRAINT ck_pairs_order CHECK (user1_id < user2_id),
    CONSTRAINT uq_pairs_event_users UNIQUE (event_id, user1_id, user2_id)
);

-- Один участник не может иметь более одной активной пары в событии.
CREATE UNIQUE INDEX uq_pairs_active_user1 ON pairs (event_id, user1_id)
    WHERE status IN ('PENDING', 'CONFIRMED');
CREATE UNIQUE INDEX uq_pairs_active_user2 ON pairs (event_id, user2_id)
    WHERE status IN ('PENDING', 'CONFIRMED');
CREATE INDEX idx_pairs_event_status ON pairs (event_id, status);

CREATE TABLE pair_confirmations (
    id           BIGSERIAL PRIMARY KEY,
    pair_id      BIGINT      NOT NULL REFERENCES pairs (id),
    user_id      BIGINT      NOT NULL REFERENCES users (id),
    status       VARCHAR(16) NOT NULL,
    responded_at TIMESTAMPTZ,
    CONSTRAINT uq_pair_confirmations UNIQUE (pair_id, user_id)
);

CREATE TABLE pair_restrictions (
    id           BIGSERIAL PRIMARY KEY,
    event_id     BIGINT      NOT NULL REFERENCES events (id),
    user_low_id  BIGINT      NOT NULL REFERENCES users (id),
    user_high_id BIGINT      NOT NULL REFERENCES users (id),
    reason       VARCHAR(32) NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_pair_restrictions UNIQUE (event_id, user_low_id, user_high_id),
    CONSTRAINT ck_pair_restrictions_order CHECK (user_low_id < user_high_id)
);

CREATE TABLE processed_updates (
    update_id    BIGINT PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE outbox_messages (
    id               BIGSERIAL PRIMARY KEY,
    telegram_chat_id BIGINT       NOT NULL,
    message_type     VARCHAR(64)  NOT NULL,
    payload          VARCHAR(16384) NOT NULL,
    dedup_key        VARCHAR(128),
    status           VARCHAR(16)  NOT NULL,
    attempts         INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ  NOT NULL,
    last_error       VARCHAR(2000),
    created_at       TIMESTAMPTZ  NOT NULL,
    sent_at          TIMESTAMPTZ,
    CONSTRAINT uq_outbox_dedup_key UNIQUE (dedup_key)
);

CREATE INDEX idx_outbox_pending ON outbox_messages (status, next_attempt_at);

CREATE TABLE event_stage_executions (
    id          BIGSERIAL PRIMARY KEY,
    event_id    BIGINT      NOT NULL REFERENCES events (id),
    stage       VARCHAR(64) NOT NULL,
    executed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_event_stage_executions UNIQUE (event_id, stage)
);
