package io.github.beforeg.a1ex.infra.image;

import java.time.Instant;

/**
 * 一条消息图片的元数据。
 *
 * @param id 图片 id
 * @param messageId 所属消息
 * @param ordinal 同一条消息里的序号
 * @param mimeType MIME 类型
 * @param fileName 磁盘文件名（在数据目录 files/images/ 下）
 * @param sizeBytes 字节数
 * @param createdAt 上传时间
 */
public record MessageImage(
        String id,
        String messageId,
        int ordinal,
        String mimeType,
        String fileName,
        long sizeBytes,
        Instant createdAt) {}
