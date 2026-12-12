-- AI reply drafts (FR-RAG-1..7, FR-APR-1..5). A draft is a suggestion only: nothing reaches the customer until an
-- agent approves it (Phase 7), which creates the AGENT_REPLY message that points back here.
CREATE TABLE ai_drafts (
    id                       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ticket_id                BIGINT        NOT NULL REFERENCES tickets (id) ON DELETE CASCADE,
    status                   VARCHAR(25)   NOT NULL,
    ai_original_content      TEXT,                     -- what the model wrote; never modified after insert
    final_content            TEXT,                     -- the agent's edited or approved text
    edited                   BOOLEAN       NOT NULL DEFAULT FALSE,
    human_authored           BOOLEAN       NOT NULL DEFAULT FALSE,  -- written without usable AI content
    confidence               NUMERIC(4, 3),
    retrieval_top_similarity NUMERIC(4, 3),
    model_name               VARCHAR(100),
    prompt_version           VARCHAR(30),
    latency_ms               INT,
    error_message            VARCHAR(1000),
    rejection_reason         VARCHAR(500),
    requested_by_id          BIGINT        NOT NULL REFERENCES users (id),
    reviewed_by_id           BIGINT        REFERENCES users (id),
    reviewed_at              TIMESTAMPTZ,
    version                  BIGINT        NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT ck_ai_drafts_status CHECK (status IN
        ('DRAFT', 'APPROVED', 'REJECTED', 'SUPERSEDED', 'INSUFFICIENT_CONTEXT', 'FAILED')),
    CONSTRAINT ck_ai_drafts_confidence CHECK (confidence IS NULL OR confidence BETWEEN 0 AND 1),
    CONSTRAINT ck_ai_drafts_similarity CHECK (retrieval_top_similarity IS NULL
        OR retrieval_top_similarity BETWEEN -1 AND 1),
    CONSTRAINT ck_ai_drafts_latency CHECK (latency_ms IS NULL OR latency_ms >= 0),
    CONSTRAINT ck_ai_drafts_reviewed CHECK ((reviewed_by_id IS NULL) = (reviewed_at IS NULL))
);

CREATE INDEX ix_ai_drafts_ticket_created ON ai_drafts (ticket_id, created_at DESC);
-- At most one open draft per ticket. INSUFFICIENT_CONTEXT counts as open because an agent can still approve it
-- after writing the reply themselves.
CREATE UNIQUE INDEX uq_ai_drafts_open_per_ticket ON ai_drafts (ticket_id)
    WHERE status IN ('DRAFT', 'INSUFFICIENT_CONTEXT');

-- What the draft cited, copied at generation time, so the citation still reads correctly after the document
-- is changed or deleted. chunk_id links to the live chunk while it exists.
CREATE TABLE draft_citations (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    draft_id       BIGINT        NOT NULL REFERENCES ai_drafts (id) ON DELETE CASCADE,
    chunk_id       BIGINT        REFERENCES document_chunks (id) ON DELETE SET NULL,
    document_id    BIGINT,                     -- snapshot, deliberately not a foreign key
    document_title VARCHAR(200)  NOT NULL,
    chunk_index    INT           NOT NULL,
    page_number    INT,
    excerpt        TEXT          NOT NULL,     -- about 1,000 characters of the cited chunk
    similarity     NUMERIC(4, 3) NOT NULL,
    rank           INT           NOT NULL,     -- the [n] used in the draft text
    CONSTRAINT uq_draft_citations_rank UNIQUE (draft_id, rank),
    CONSTRAINT ck_draft_citations_rank CHECK (rank > 0)
);

-- ON DELETE SET NULL on chunk_id needs an index to avoid a full scan when a document's chunks are deleted.
CREATE INDEX ix_draft_citations_chunk ON draft_citations (chunk_id);

ALTER TABLE ticket_messages
    ADD CONSTRAINT fk_ticket_messages_draft FOREIGN KEY (draft_id) REFERENCES ai_drafts (id);
