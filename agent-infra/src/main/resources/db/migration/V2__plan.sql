-- 计划与计划步骤（M6-2）
-- 约定同 V1：主键 TEXT（UUID），时间 ISO-8601 字符串，状态用小写枚举值。
-- 计划落库后，「重启不重复执行已完成的写操作」靠步骤状态保证：只执行 pending 的步骤。

CREATE TABLE plan (
    id              TEXT PRIMARY KEY,
    conversation_id TEXT NOT NULL REFERENCES conversation (id) ON DELETE CASCADE,
    goal            TEXT NOT NULL,
    status          TEXT NOT NULL CHECK (status IN ('pending', 'running', 'done', 'failed', 'cancelled', 'suspended')),
    created_at      TEXT NOT NULL,
    updated_at      TEXT NOT NULL
);
CREATE INDEX idx_plan_conversation ON plan (conversation_id, created_at);

CREATE TABLE plan_step (
    id          TEXT PRIMARY KEY,
    plan_id     TEXT NOT NULL REFERENCES plan (id) ON DELETE CASCADE,
    ordinal     INTEGER NOT NULL,
    title       TEXT NOT NULL,
    status      TEXT NOT NULL CHECK (status IN ('pending', 'running', 'done', 'failed')),
    result      TEXT,
    started_at  TEXT,
    finished_at TEXT
);
CREATE UNIQUE INDEX ux_plan_step_ordinal ON plan_step (plan_id, ordinal);
