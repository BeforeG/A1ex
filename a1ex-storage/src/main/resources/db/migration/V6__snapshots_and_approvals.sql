CREATE TABLE file_snapshots (
    id TEXT PRIMARY KEY NOT NULL,
    workspace_id TEXT NOT NULL REFERENCES workspaces(id) ON DELETE CASCADE,
    path TEXT NOT NULL,
    created_at TEXT NOT NULL,
    size_bytes INTEGER NOT NULL CHECK (size_bytes >= 0)
);

CREATE INDEX snapshots_by_workspace ON file_snapshots(workspace_id, created_at DESC);

CREATE INDEX snapshots_by_file ON file_snapshots(workspace_id, path, created_at DESC);

ALTER TABLE tool_approvals ADD COLUMN conversation_id TEXT;

UPDATE alarms SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE created_at IS NULL;

UPDATE plans SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE created_at IS NULL;

UPDATE price_watches SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE created_at IS NULL;
