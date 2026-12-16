-- Explicit initialization only; never run automatically on application startup.
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS billing_chunks (
    id TEXT PRIMARY KEY,
    document_id TEXT NOT NULL,
    content TEXT NOT NULL,
    source TEXT NOT NULL,
    start_offset INTEGER NOT NULL,
    end_offset INTEGER NOT NULL,
    section_ids TEXT[] NOT NULL,
    embedding VECTOR(768) NOT NULL,
    embedding_model TEXT NOT NULL,
    chunking_configuration TEXT NOT NULL,
    embedding_prefix TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT valid_offsets CHECK (start_offset >= 0 AND end_offset > start_offset)
);
-- No approximate vector index for this exact-search baseline.
