CREATE TABLE mcp_servers (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    transport TEXT NOT NULL,
    command TEXT,
    args TEXT NOT NULL,
    env TEXT NOT NULL,
    url TEXT,
    enabled INTEGER NOT NULL
);

CREATE TABLE cli_tools (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    description TEXT,
    command_template TEXT NOT NULL,
    risk_level TEXT NOT NULL,
    timeout_seconds INTEGER NOT NULL CHECK (timeout_seconds > 0),
    enabled INTEGER NOT NULL
);

CREATE TABLE scheduled_tasks (
    id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL,
    description TEXT,
    schedule_type TEXT NOT NULL,
    cron_expression TEXT,
    run_at TEXT,
    prompt TEXT NOT NULL,
    provider_id TEXT,
    model_id TEXT,
    workspace_id TEXT REFERENCES workspaces(id) ON DELETE SET NULL,
    deliver_briefing INTEGER NOT NULL,
    enabled INTEGER NOT NULL,
    next_run_at TEXT,
    last_run_at TEXT,
    last_run_status TEXT
);

CREATE TABLE briefings (
    id TEXT PRIMARY KEY NOT NULL,
    task_id TEXT REFERENCES scheduled_tasks(id) ON DELETE SET NULL,
    title TEXT NOT NULL,
    category TEXT NOT NULL,
    content_markdown TEXT NOT NULL,
    unread INTEGER NOT NULL,
    pinned INTEGER NOT NULL,
    created_at TEXT NOT NULL
);

CREATE TABLE alarms (
    id TEXT PRIMARY KEY NOT NULL,
    title TEXT NOT NULL,
    trigger_at TEXT NOT NULL,
    repeat_rule TEXT,
    note TEXT,
    sound_key TEXT,
    status TEXT NOT NULL
);

CREATE TABLE plans (
    id TEXT PRIMARY KEY NOT NULL,
    title TEXT NOT NULL,
    category TEXT NOT NULL,
    description TEXT,
    target_date TEXT,
    priority INTEGER NOT NULL,
    completion_percentage INTEGER NOT NULL CHECK (completion_percentage BETWEEN 0 AND 100)
);

CREATE TABLE plan_items (
    id TEXT PRIMARY KEY NOT NULL,
    plan_id TEXT NOT NULL REFERENCES plans(id) ON DELETE CASCADE,
    parent_id TEXT,
    title TEXT NOT NULL,
    due_date TEXT,
    priority INTEGER NOT NULL,
    completed INTEGER NOT NULL,
    UNIQUE (plan_id, id),
    FOREIGN KEY (plan_id, parent_id) REFERENCES plan_items(plan_id, id) ON DELETE CASCADE
);

CREATE TABLE price_watches (
    id TEXT PRIMARY KEY NOT NULL,
    product_name TEXT NOT NULL,
    category TEXT NOT NULL,
    target_price TEXT NOT NULL,
    currency TEXT NOT NULL,
    notes TEXT
);

CREATE TABLE price_snapshots (
    id TEXT PRIMARY KEY NOT NULL,
    watch_id TEXT NOT NULL REFERENCES price_watches(id) ON DELETE CASCADE,
    source_name TEXT NOT NULL,
    price TEXT NOT NULL,
    url TEXT,
    in_stock INTEGER NOT NULL,
    captured_at TEXT NOT NULL
);

CREATE TABLE email_configs (
    id TEXT PRIMARY KEY NOT NULL,
    host TEXT NOT NULL,
    port INTEGER NOT NULL CHECK (port BETWEEN 1 AND 65535),
    username TEXT NOT NULL,
    from_address TEXT NOT NULL,
    start_tls INTEGER NOT NULL
);

CREATE TABLE email_drafts (
    id TEXT PRIMARY KEY NOT NULL,
    config_id TEXT REFERENCES email_configs(id) ON DELETE SET NULL,
    to_address TEXT NOT NULL,
    subject TEXT NOT NULL,
    body_markdown TEXT NOT NULL,
    approval_status TEXT NOT NULL,
    created_at TEXT NOT NULL,
    sent_at TEXT
);

CREATE TABLE usage_stats (
    provider_id TEXT NOT NULL,
    model_id TEXT NOT NULL,
    day TEXT NOT NULL,
    prompt_tokens INTEGER NOT NULL,
    completion_tokens INTEGER NOT NULL,
    estimated_cost TEXT NOT NULL,
    PRIMARY KEY (provider_id, model_id, day)
);

CREATE INDEX scheduled_due ON scheduled_tasks(enabled, next_run_at);

CREATE INDEX briefing_inbox ON briefings(unread, pinned DESC, created_at DESC);

CREATE INDEX alarm_due ON alarms(status, trigger_at);

CREATE INDEX watch_history ON price_snapshots(watch_id, captured_at DESC);

CREATE INDEX draft_history ON email_drafts(created_at DESC);

CREATE INDEX usage_day ON usage_stats(day DESC);
