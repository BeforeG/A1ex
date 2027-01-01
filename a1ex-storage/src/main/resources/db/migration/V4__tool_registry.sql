ALTER TABLE mcp_servers ADD COLUMN discovered_tools TEXT NOT NULL DEFAULT '[]';

ALTER TABLE mcp_servers ADD COLUMN sync_status TEXT NOT NULL DEFAULT 'NEW';

CREATE TABLE tool_settings (
    name TEXT PRIMARY KEY NOT NULL,
    enabled INTEGER NOT NULL,
    risk_level TEXT,
    approval_policy TEXT
);
