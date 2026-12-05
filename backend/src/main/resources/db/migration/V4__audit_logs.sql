-- Append-only: the application never runs UPDATE or DELETE on this table (FR-AUD-3).
CREATE TABLE audit_logs (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- NULL for SYSTEM/AI actions and for failed logins with an unknown email.
    actor_user_id BIGINT      REFERENCES users (id),
    actor_type    VARCHAR(10) NOT NULL,
    action        VARCHAR(50) NOT NULL,
    entity_type   VARCHAR(30) NOT NULL,
    entity_id     BIGINT,
    details       JSONB,      -- must never contain secrets or passwords
    ip_address    VARCHAR(45),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_audit_logs_actor_type CHECK (actor_type IN ('USER', 'SYSTEM', 'AI'))
);

CREATE INDEX ix_audit_logs_entity     ON audit_logs (entity_type, entity_id);
CREATE INDEX ix_audit_logs_actor      ON audit_logs (actor_user_id);
CREATE INDEX ix_audit_logs_created_at ON audit_logs (created_at DESC);
