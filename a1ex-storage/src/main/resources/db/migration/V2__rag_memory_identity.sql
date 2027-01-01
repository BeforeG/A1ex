CREATE TABLE personas (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    tagline TEXT NOT NULL,
    avatar_key TEXT NOT NULL,
    soul_markdown TEXT NOT NULL,
    agent_markdown TEXT NOT NULL,
    temperature REAL NOT NULL,
    built_in INTEGER NOT NULL,
    is_default INTEGER NOT NULL
);

CREATE TABLE memories (
    id TEXT PRIMARY KEY NOT NULL,
    layer TEXT NOT NULL,
    content TEXT NOT NULL,
    importance INTEGER NOT NULL CHECK (importance BETWEEN 1 AND 5),
    confidence REAL NOT NULL CHECK (confidence BETWEEN 0 AND 1),
    tags TEXT NOT NULL,
    pinned INTEGER NOT NULL,
    source_conversation_id TEXT REFERENCES conversations(id) ON DELETE SET NULL,
    embedding BLOB,
    access_count INTEGER NOT NULL,
    last_accessed_at TEXT,
    created_at TEXT NOT NULL
);

CREATE TABLE user_profile_traits (
    id TEXT PRIMARY KEY NOT NULL,
    category TEXT NOT NULL,
    trait_key TEXT NOT NULL,
    trait_value TEXT NOT NULL,
    confidence REAL NOT NULL CHECK (confidence BETWEEN 0 AND 1),
    evidence_count INTEGER NOT NULL,
    user_verified INTEGER NOT NULL,
    updated_at TEXT NOT NULL,
    UNIQUE (category, trait_key)
);

CREATE TABLE rag_collections (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    description TEXT,
    workspace_id TEXT REFERENCES workspaces(id) ON DELETE SET NULL,
    created_at TEXT NOT NULL
);

CREATE TABLE rag_documents (
    id TEXT PRIMARY KEY NOT NULL,
    collection_id TEXT NOT NULL REFERENCES rag_collections(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    source_path TEXT,
    sha256 TEXT NOT NULL,
    created_at TEXT NOT NULL,
    UNIQUE (collection_id, sha256)
);

CREATE TABLE rag_chunks (
    rowid INTEGER PRIMARY KEY,
    id TEXT NOT NULL UNIQUE,
    doc_id TEXT NOT NULL REFERENCES rag_documents(id) ON DELETE CASCADE,
    chunk_index INTEGER NOT NULL,
    content TEXT NOT NULL,
    page INTEGER,
    section TEXT,
    embedding BLOB,
    UNIQUE (doc_id, chunk_index)
);

CREATE UNIQUE INDEX one_default_persona ON personas(is_default) WHERE is_default = 1;

CREATE INDEX memory_recall ON memories(layer, pinned DESC, importance DESC);

CREATE INDEX collection_workspace ON rag_collections(workspace_id);

CREATE VIRTUAL TABLE rag_chunks_fts USING fts5(content, content='rag_chunks', content_rowid='rowid', tokenize='unicode61');

CREATE TRIGGER chunk_insert AFTER INSERT ON rag_chunks BEGIN
    INSERT INTO rag_chunks_fts(rowid, content) VALUES (new.rowid, new.content);
END;

CREATE TRIGGER chunk_delete AFTER DELETE ON rag_chunks BEGIN
    INSERT INTO rag_chunks_fts(rag_chunks_fts, rowid, content) VALUES ('delete', old.rowid, old.content);
END;

CREATE TRIGGER chunk_update AFTER UPDATE OF content ON rag_chunks BEGIN
    INSERT INTO rag_chunks_fts(rag_chunks_fts, rowid, content) VALUES ('delete', old.rowid, old.content);
    INSERT INTO rag_chunks_fts(rowid, content) VALUES (new.rowid, new.content);
END;
