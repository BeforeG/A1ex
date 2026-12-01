package io.github.beforeg.a1ex.infra.knowledge;

/**
 * 切块正文与它的向量。
 *
 * @param content 切块正文
 * @param embedding 向量（长度由嵌入模型决定，bge-small-zh 是 512）
 */
public record EmbeddedChunk(String content, float[] embedding) {

    public EmbeddedChunk {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("切块正文不能为空");
        }
        if (embedding == null || embedding.length == 0) {
            throw new IllegalArgumentException("切块向量不能为空");
        }
    }
}
