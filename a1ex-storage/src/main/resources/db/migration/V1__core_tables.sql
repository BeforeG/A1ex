CREATE TABLE provider_configs (
    id TEXT PRIMARY KEY NOT NULL,
    display_name TEXT NOT NULL,
    provider_type TEXT NOT NULL,
    auth_mode TEXT NOT NULL,
    base_url TEXT NOT NULL,
    default_model TEXT NOT NULL,
    extra_headers TEXT NOT NULL,
    credential_ref TEXT,
    context_window_override INTEGER,
    enabled INTEGER NOT NULL,
    is_default INTEGER NOT NULL
);

CREATE TABLE workspaces (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    root_path TEXT NOT NULL UNIQUE COLLATE NOCASE,
    description TEXT,
    default_approval_policy TEXT NOT NULL,
    last_opened_at TEXT
);

CREATE TABLE conversations (
    id TEXT PRIMARY KEY NOT NULL,
    title TEXT NOT NULL,
    workspace_id TEXT REFERENCES workspaces(id) ON DELETE SET NULL,
    provider_id TEXT REFERENCES provider_configs(id) ON DELETE SET NULL,
    model_id TEXT,
    persona_id TEXT REFERENCES personas(id) ON DELETE SET NULL,
    rag_collection_ids TEXT NOT NULL,
    summary_text TEXT,
    summary_up_to_msg_id TEXT,
    estimated_tokens INTEGER NOT NULL,
    compacted_count INTEGER NOT NULL,
    archived INTEGER NOT NULL,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE messages (
    id TEXT PRIMARY KEY NOT NULL,
    conversation_id TEXT NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    role TEXT NOT NULL,
    content TEXT NOT NULL,
    thinking TEXT,
    tool_calls TEXT NOT NULL,
    citations TEXT NOT NULL,
    prompt_tokens INTEGER NOT NULL,
    completion_tokens INTEGER NOT NULL,
    created_at TEXT NOT NULL
);

CREATE TABLE tool_approvals (
    id TEXT PRIMARY KEY NOT NULL,
    run_id TEXT NOT NULL,
    call_id TEXT NOT NULL,
    tool_name TEXT NOT NULL,
    summary TEXT NOT NULL,
    arguments_json TEXT NOT NULL,
    risk_level TEXT NOT NULL,
    status TEXT NOT NULL,
    note TEXT,
    created_at TEXT NOT NULL,
    resolved_at TEXT
);

CREATE TABLE audit_logs (
    id TEXT PRIMARY KEY NOT NULL,
    action TEXT NOT NULL,
    resource TEXT NOT NULL,
    details TEXT,
    success INTEGER NOT NULL,
    created_at TEXT NOT NULL
);

CREATE UNIQUE INDEX one_default_provider ON provider_configs(is_default) WHERE is_default = 1;

CREATE INDEX conversation_activity ON conversations(archived, updated_at DESC);

CREATE INDEX conversation_messages ON messages(conversation_id, created_at);

CREATE INDEX approval_queue ON tool_approvals(status, created_at);

CREATE INDEX audit_recent ON audit_logs(created_at DESC);
