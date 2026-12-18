-- v2.0 «Молитвенные Друзья»: базовые справочники и роли.

CREATE TABLE regions (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(128) NOT NULL,
    active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_regions_name UNIQUE (name)
);

INSERT INTO regions (name, active, created_at, updated_at) VALUES
    ('Центральный', TRUE, now(), now()),
    ('Приволжье', TRUE, now(), now()),
    ('Северо-Запад', TRUE, now(), now()),
    ('Урал', TRUE, now(), now())
ON CONFLICT (name) DO NOTHING;

CREATE TABLE administrators (
    id          BIGSERIAL PRIMARY KEY,
    telegram_id BIGINT      NOT NULL,
    role        VARCHAR(32) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_administrators_telegram_id UNIQUE (telegram_id),
    CONSTRAINT ck_administrators_role CHECK (role IN ('OWNER', 'SUPERADMIN', 'ADMIN'))
);

CREATE TABLE participants (
    id                      BIGSERIAL PRIMARY KEY,
    last_name               VARCHAR(128) NOT NULL,
    first_name              VARCHAR(128) NOT NULL,
    middle_name             VARCHAR(128),
    region_id               BIGINT       NOT NULL REFERENCES regions (id),
    contact                 VARCHAR(1000) NOT NULL,
    cross_region_consent    BOOLEAN      NOT NULL DEFAULT FALSE,
    representative_user_id  BIGINT       NOT NULL REFERENCES users (id),
    telegram_user_id        BIGINT       REFERENCES users (id),
    distinguishing_note     VARCHAR(255),
    waiting_priority        INTEGER      NOT NULL DEFAULT 0,
    missed_conditions       INTEGER      NOT NULL DEFAULT 0,
    deletion_requested_at   TIMESTAMPTZ,
    deletion_due_at         TIMESTAMPTZ,
    deleted_at              TIMESTAMPTZ,
    created_at              TIMESTAMPTZ  NOT NULL,
    updated_at              TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_participants_waiting_priority CHECK (waiting_priority >= 0),
    CONSTRAINT ck_participants_missed_conditions CHECK (missed_conditions >= 0)
);

CREATE INDEX idx_participants_representative ON participants (representative_user_id);
CREATE INDEX idx_participants_region ON participants (region_id);
CREATE INDEX idx_participants_active ON participants (deleted_at);

CREATE TABLE bot_sessions (
    user_id    BIGINT       PRIMARY KEY REFERENCES users (id),
    context    VARCHAR(32)  NOT NULL,
    step       VARCHAR(64)  NOT NULL,
    payload    VARCHAR(4000),
    updated_at TIMESTAMPTZ  NOT NULL
);

CREATE TABLE reports (
    id                    BIGSERIAL PRIMARY KEY,
    author_user_id        BIGINT       NOT NULL REFERENCES users (id),
    participant_id        BIGINT       REFERENCES participants (id),
    type                  VARCHAR(32)  NOT NULL,
    text                  VARCHAR(4000) NOT NULL,
    status                VARCHAR(32)  NOT NULL,
    response              VARCHAR(4000),
    responded_by_user_id  BIGINT       REFERENCES users (id),
    created_at            TIMESTAMPTZ  NOT NULL,
    updated_at            TIMESTAMPTZ  NOT NULL,
    responded_at          TIMESTAMPTZ,
    CONSTRAINT ck_reports_type CHECK (type IN ('QUESTION', 'COMPLAINT', 'TECHNICAL', 'OTHER', 'REVIEW')),
    CONSTRAINT ck_reports_status CHECK (status IN ('NEW', 'IN_PROGRESS', 'ANSWERED', 'CLOSED'))
);

CREATE INDEX idx_reports_type_status ON reports (type, status);

CREATE TABLE audit_log (
    id             BIGSERIAL PRIMARY KEY,
    actor_user_id  BIGINT       REFERENCES users (id),
    action         VARCHAR(64)  NOT NULL,
    entity_type    VARCHAR(64)  NOT NULL,
    entity_id      BIGINT,
    details        VARCHAR(4000),
    created_at     TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_audit_log_created ON audit_log (created_at);
CREATE INDEX idx_audit_log_entity ON audit_log (entity_type, entity_id);

CREATE TABLE event_list_versions (
    id         BIGSERIAL PRIMARY KEY,
    event_id   BIGINT      NOT NULL REFERENCES events (id),
    version    INTEGER     NOT NULL,
    reason     VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_event_list_versions UNIQUE (event_id, version),
    CONSTRAINT ck_event_list_versions_version CHECK (version > 0)
);

CREATE TABLE event_list_entries (
    id              BIGSERIAL PRIMARY KEY,
    list_version_id BIGINT  NOT NULL REFERENCES event_list_versions (id) ON DELETE CASCADE,
    participant_id  BIGINT  NOT NULL REFERENCES participants (id),
    number          INTEGER NOT NULL,
    CONSTRAINT uq_event_list_entries_number UNIQUE (list_version_id, number),
    CONSTRAINT uq_event_list_entries_participant UNIQUE (list_version_id, participant_id),
    CONSTRAINT ck_event_list_entries_number CHECK (number > 0)
);

ALTER TABLE events
    ADD COLUMN cross_region_enabled BOOLEAN NOT NULL DEFAULT TRUE;
