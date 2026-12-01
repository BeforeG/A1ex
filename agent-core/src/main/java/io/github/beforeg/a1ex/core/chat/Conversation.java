package io.github.beforeg.a1ex.core.chat;

/**
 * 一个会话。
 *
 * @param id 会话 id（UUID）
 * @param title 标题，默认取第一条用户消息的前几十个字
 * @param createdAt 创建时间（ISO-8601 字符串）
 * @param updatedAt 最后更新时间
 */
public record Conversation(String id, String title, String createdAt, String updatedAt) {}
