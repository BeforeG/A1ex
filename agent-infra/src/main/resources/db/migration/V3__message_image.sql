-- 消息图片（M7-3）：图片文件存在磁盘 files/images/，这里只存元数据。
CREATE TABLE message_image (
    id          TEXT PRIMARY KEY,
    message_id  TEXT NOT NULL REFERENCES message (id) ON DELETE CASCADE,
    ordinal     INTEGER NOT NULL,
    mime_type   TEXT NOT NULL,
    file_name   TEXT NOT NULL,
    size_bytes  INTEGER NOT NULL,
    created_at  TEXT NOT NULL
);
CREATE UNIQUE INDEX ux_message_image_ordinal ON message_image (message_id, ordinal);
