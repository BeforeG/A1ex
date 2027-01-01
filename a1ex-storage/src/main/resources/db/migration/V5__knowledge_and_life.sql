CREATE VIRTUAL TABLE rag_terms_fts USING fts5(terms, tokenize='unicode61');

CREATE TRIGGER remove_chunk_terms AFTER DELETE ON rag_chunks BEGIN
    DELETE FROM rag_terms_fts WHERE rowid = old.rowid;
END;

CREATE TRIGGER invalidate_chunk_terms AFTER UPDATE OF content ON rag_chunks BEGIN
    DELETE FROM rag_terms_fts WHERE rowid = old.rowid;
END;

ALTER TABLE rag_documents ADD COLUMN char_count INTEGER NOT NULL DEFAULT 0;

ALTER TABLE email_configs ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1;

ALTER TABLE email_configs ADD COLUMN secret_ref TEXT;

ALTER TABLE email_drafts ADD COLUMN delivery_status TEXT NOT NULL DEFAULT 'DRAFT';

ALTER TABLE email_drafts ADD COLUMN error_message TEXT;

UPDATE email_drafts SET delivery_status = 'SENT' WHERE sent_at IS NOT NULL;

CREATE INDEX memories_by_content ON memories(layer, content COLLATE NOCASE);

ALTER TABLE alarms ADD COLUMN created_at TEXT;

ALTER TABLE plans ADD COLUMN created_at TEXT;

ALTER TABLE price_watches ADD COLUMN created_at TEXT;
