-- 账号与会话（M9-1）
-- 单用户桌面版保留在 legacy/desktop-single-user 分支；这条线开始支持多用户。

CREATE TABLE app_user (
    id            TEXT PRIMARY KEY,
    username      TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    display_name  TEXT,
    role          TEXT NOT NULL CHECK (role IN ('admin', 'user')),
    enabled       INTEGER NOT NULL DEFAULT 1,
    created_at    TEXT NOT NULL,
    last_login_at TEXT
);
CREATE UNIQUE INDEX ux_app_user_username ON app_user (username);

-- 只存会话 token 的 SHA-256，不存明文；过期时间用于滑动续期
CREATE TABLE user_session (
    id           TEXT PRIMARY KEY,
    user_id      TEXT NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash   TEXT NOT NULL,
    created_at   TEXT NOT NULL,
    expires_at   TEXT NOT NULL,
    last_seen_at TEXT NOT NULL
);
CREATE UNIQUE INDEX ux_user_session_token ON user_session (token_hash);
CREATE INDEX idx_user_session_user ON user_session (user_id, expires_at);
