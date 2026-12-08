-- Knowledge base (FR-KB-1..4). The uploaded file itself is never stored (decision D-2): its text is extracted
-- and chunked during the upload request, and only the chunks are kept.
CREATE TABLE knowledge_documents (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title             VARCHAR(200)  NOT NULL,
    original_filename VARCHAR(255)  NOT NULL,  -- sanitized
    content_type      VARCHAR(100)  NOT NULL,  -- detected from the content, not taken from the client
    size_bytes        BIGINT        NOT NULL,
    checksum_sha256   CHAR(64)      NOT NULL,
    status            VARCHAR(20)   NOT NULL DEFAULT 'UPLOADED',
    error_message     VARCHAR(1000),
    chunk_count       INT           NOT NULL DEFAULT 0,
    embedding_model   VARCHAR(100),             -- the model that produced the vectors, for re-embedding later
    uploaded_by_id    BIGINT        NOT NULL REFERENCES users (id),
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_knowledge_documents_checksum UNIQUE (checksum_sha256),
    CONSTRAINT ck_knowledge_documents_status CHECK (status IN ('UPLOADED', 'PROCESSING', 'READY', 'FAILED')),
    CONSTRAINT ck_knowledge_documents_size CHECK (size_bytes > 0),
    CONSTRAINT ck_knowledge_documents_checksum CHECK (checksum_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_knowledge_documents_chunk_count CHECK (chunk_count >= 0)
);

CREATE INDEX ix_knowledge_documents_created_at ON knowledge_documents (created_at DESC);

CREATE TABLE document_chunks (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id BIGINT      NOT NULL REFERENCES knowledge_documents (id) ON DELETE CASCADE,
    chunk_index INT         NOT NULL,
    page_number INT,                    -- PDFs only
    content     TEXT        NOT NULL,
    token_count INT         NOT NULL,
    -- NULL until the async step embeds the chunk. Retrieval only reads READY documents, whose chunks all have one.
    embedding   vector(768),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Also serves lookups by document_id (leading column), so no separate index is needed for the foreign key.
    CONSTRAINT uq_document_chunks_document_index UNIQUE (document_id, chunk_index),
    CONSTRAINT ck_document_chunks_page CHECK (page_number IS NULL OR page_number > 0),
    CONSTRAINT ck_document_chunks_tokens CHECK (token_count > 0)
);

-- Cosine distance (<=>) for semantic search. Rows with a NULL embedding are simply not indexed.
CREATE INDEX ix_document_chunks_embedding ON document_chunks USING hnsw (embedding vector_cosine_ops);
