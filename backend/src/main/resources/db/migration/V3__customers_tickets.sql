CREATE TABLE customers (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name       VARCHAR(120) NOT NULL,
    email      VARCHAR(255) NOT NULL,
    company    VARCHAR(120),
    phone      VARCHAR(40),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_customers_email UNIQUE (email),
    CONSTRAINT ck_customers_email_lower CHECK (email = lower(email))
);

CREATE INDEX ix_customers_name_lower    ON customers (lower(name));
CREATE INDEX ix_customers_company_lower ON customers (lower(company));

CREATE TABLE tickets (
    id                            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_id                   BIGINT       NOT NULL REFERENCES customers (id),
    subject                       VARCHAR(200) NOT NULL,
    status                        VARCHAR(30)  NOT NULL DEFAULT 'OPEN',
    priority                      VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM',
    category                      VARCHAR(20)  NOT NULL DEFAULT 'GENERAL',
    assigned_to_id                BIGINT       REFERENCES users (id),
    created_by_id                 BIGINT       NOT NULL REFERENCES users (id),
    classification_status         VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    -- The AI's original suggestion, kept even after a manual override (FR-CLS-3).
    ai_category                   VARCHAR(20),
    ai_priority                   VARCHAR(10),
    ai_confidence                 NUMERIC(4, 3),
    ai_rationale                  VARCHAR(500),
    classification_prompt_version VARCHAR(30),
    escalation_reason             VARCHAR(300),
    version                       BIGINT       NOT NULL DEFAULT 0,  -- JPA @Version
    created_at                    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    resolved_at                   TIMESTAMPTZ,
    CONSTRAINT ck_tickets_status CHECK (status IN
        ('OPEN', 'IN_PROGRESS', 'WAITING_ON_CUSTOMER', 'ESCALATED', 'RESOLVED', 'CLOSED')),
    CONSTRAINT ck_tickets_priority CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    CONSTRAINT ck_tickets_category CHECK (category IN
        ('BILLING', 'TECHNICAL', 'ACCOUNT', 'SHIPPING', 'PRODUCT', 'GENERAL', 'OTHER')),
    CONSTRAINT ck_tickets_classification_status CHECK (classification_status IN
        ('PENDING', 'COMPLETED', 'FAILED', 'OVERRIDDEN')),
    CONSTRAINT ck_tickets_ai_priority CHECK (ai_priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    CONSTRAINT ck_tickets_ai_category CHECK (ai_category IN
        ('BILLING', 'TECHNICAL', 'ACCOUNT', 'SHIPPING', 'PRODUCT', 'GENERAL', 'OTHER')),
    CONSTRAINT ck_tickets_ai_confidence CHECK (ai_confidence BETWEEN 0 AND 1)
);

CREATE INDEX ix_tickets_status            ON tickets (status);
CREATE INDEX ix_tickets_assignee_status   ON tickets (assigned_to_id, status);
CREATE INDEX ix_tickets_customer          ON tickets (customer_id);
CREATE INDEX ix_tickets_created_at        ON tickets (created_at DESC);

CREATE TABLE ticket_messages (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ticket_id      BIGINT      NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
    type           VARCHAR(20) NOT NULL,
    -- NULL means a customer message (entered by an agent, decision D-4).
    author_user_id BIGINT      REFERENCES users (id),
    body           TEXT        NOT NULL,  -- max 10,000 chars, enforced in the application
    -- Set for approved AI-assisted replies. The FK to ai_drafts is added in V6.
    draft_id       BIGINT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_ticket_messages_type CHECK (type IN ('CUSTOMER', 'AGENT_REPLY', 'INTERNAL_NOTE'))
);

CREATE INDEX ix_ticket_messages_ticket_created ON ticket_messages (ticket_id, created_at);
