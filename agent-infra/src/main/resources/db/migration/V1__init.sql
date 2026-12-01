-- A1ex 初始表结构（M1-2）
-- 约定：主键用 TEXT（UUID），时间用 ISO-8601 字符串（SQLite 无日期类型），布尔用 INTEGER 0/1。
-- 以后改结构只能新增 V2、V3... 脚本，不要改这个文件。

-- ---------- 对话 ----------
CREATE TABLE conversation (
    id          TEXT PRIMARY KEY,
    title       TEXT NOT NULL,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL,
    archived    INTEGER NOT NULL DEFAULT 0
);

-- 一条消息包含正文、思考内容与工具调用 JSON；seq 用来稳定排序
CREATE TABLE message (
    id              TEXT PRIMARY KEY,
    conversation_id TEXT NOT NULL REFERENCES conversation (id) ON DELETE CASCADE,
    seq             INTEGER NOT NULL,
    role            TEXT NOT NULL CHECK (role IN ('system', 'user', 'assistant', 'tool')),
    content         TEXT NOT NULL DEFAULT '',
    thinking        TEXT,
    tool_calls      TEXT,
    tool_call_id    TEXT,
    status          TEXT NOT NULL DEFAULT 'complete' CHECK (status IN ('complete', 'partial', 'error')),
    created_at      TEXT NOT NULL
);
CREATE INDEX idx_message_conversation ON message (conversation_id, seq);
CREATE UNIQUE INDEX ux_message_conversation_seq ON message (conversation_id, seq);

-- 工具调用审计：谁、什么时候、用什么参数、被允许还是拒绝
CREATE TABLE tool_audit (
    id              TEXT PRIMARY KEY,
    conversation_id TEXT REFERENCES conversation (id) ON DELETE SET NULL,
    tool_name       TEXT NOT NULL,
    arguments       TEXT,
    decision        TEXT NOT NULL CHECK (decision IN ('allowed', 'rejected', 'pending')),
    result          TEXT,
    created_at      TEXT NOT NULL
);
CREATE INDEX idx_tool_audit_conversation ON tool_audit (conversation_id, created_at);

-- ---------- 知识库 ----------
CREATE TABLE document (
    id          TEXT PRIMARY KEY,
    title       TEXT NOT NULL,
    source_path TEXT NOT NULL,
    format      TEXT NOT NULL CHECK (format IN ('txt', 'markdown', 'pdf', 'docx')),
    size_bytes  INTEGER NOT NULL DEFAULT 0,
    sha256      TEXT NOT NULL,
    chunk_count INTEGER NOT NULL DEFAULT 0,
    created_at  TEXT NOT NULL
);
CREATE UNIQUE INDEX ux_document_sha256 ON document (sha256);

-- 向量以 BLOB 存，启动时载入内存索引；SQLite 是唯一数据来源
CREATE TABLE chunk (
    id          TEXT PRIMARY KEY,
    document_id TEXT NOT NULL REFERENCES document (id) ON DELETE CASCADE,
    ordinal     INTEGER NOT NULL,
    content     TEXT NOT NULL,
    embedding   BLOB,
    created_at  TEXT NOT NULL
);
CREATE INDEX idx_chunk_document ON chunk (document_id, ordinal);

-- ---------- 长期记忆 ----------
CREATE TABLE memory (
    id           TEXT PRIMARY KEY,
    kind         TEXT NOT NULL CHECK (kind IN ('preference', 'fact', 'profile')),
    content      TEXT NOT NULL,
    status       TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'confirmed', 'rejected')),
    created_at   TEXT NOT NULL,
    confirmed_at TEXT
);
CREATE INDEX idx_memory_status ON memory (status, created_at);

-- ---------- 定时任务 ----------
CREATE TABLE scheduled_task (
    id          TEXT PRIMARY KEY,
    name        TEXT NOT NULL,
    prompt      TEXT NOT NULL,
    schedule    TEXT NOT NULL,
    timezone    TEXT NOT NULL,
    enabled     INTEGER NOT NULL DEFAULT 1,
    next_run_at TEXT,
    created_at  TEXT NOT NULL
);
CREATE INDEX idx_scheduled_task_next_run ON scheduled_task (enabled, next_run_at);

CREATE TABLE task_run (
    id          TEXT PRIMARY KEY,
    task_id     TEXT NOT NULL REFERENCES scheduled_task (id) ON DELETE CASCADE,
    started_at  TEXT NOT NULL,
    finished_at TEXT,
    status      TEXT NOT NULL CHECK (status IN ('running', 'done', 'failed', 'suspended')),
    summary     TEXT
);
CREATE INDEX idx_task_run_task ON task_run (task_id, started_at);

CREATE TABLE notification (
    id         TEXT PRIMARY KEY,
    kind       TEXT NOT NULL,
    title      TEXT NOT NULL,
    body       TEXT,
    read       INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL
);
CREATE INDEX idx_notification_read ON notification (read, created_at);

-- ---------- 设置与用量 ----------
CREATE TABLE setting (
    key        TEXT PRIMARY KEY,
    value      TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE usage_record (
    id                TEXT PRIMARY KEY,
    conversation_id   TEXT REFERENCES conversation (id) ON DELETE SET NULL,
    model             TEXT NOT NULL,
    prompt_tokens     INTEGER NOT NULL DEFAULT 0,
    completion_tokens INTEGER NOT NULL DEFAULT 0,
    created_at        TEXT NOT NULL
);
CREATE INDEX idx_usage_record_created ON usage_record (created_at);
