package io.github.beforeg.a1ex.core.chat;

/**
 * 一条消息。
 *
 * @param id 消息 id（UUID）
 * @param conversationId 所属会话
 * @param seq 会话内的顺序号，从 1 开始
 * @param role 角色
 * @param content 正文（工具调用消息里是工具返回的内容）
 * @param thinking 思考内容，非思考模型或没有时为 {@code null}
 * @param toolCalls 工具调用 JSON，没有时为 {@code null}
 * @param status {@code complete} / {@code partial}（用户中断）/ {@code error}
 * @param createdAt 创建时间（ISO-8601 字符串）
 */
public record ChatMessage(
        String id,
        String conversationId,
        int seq,
        MessageRole role,
        String content,
        String thinking,
        String toolCalls,
        String status,
        String createdAt) {}
