package io.github.beforeg.a1ex.infra.knowledge;

/** 知识库操作的可预期失败，消息直接给用户看。 */
public class KnowledgeException extends RuntimeException {

    public KnowledgeException(String message) {
        super(message);
    }

    public KnowledgeException(String message, Throwable cause) {
        super(message, cause);
    }
}
