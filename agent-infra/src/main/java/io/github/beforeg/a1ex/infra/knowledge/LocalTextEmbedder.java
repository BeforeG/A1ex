package io.github.beforeg.a1ex.infra.knowledge;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import java.util.ArrayList;
import java.util.List;

/**
 * 用进程内的 bge-small-zh-v1.5 量化模型算向量：模型文件打在 jar 里，不需要联网，也不需要 GPU。
 *
 * <p>这是 {@link TextEmbedder} 的生产实现，只负责把 LangChain4j 的返回类型翻译成 {@code float[]}，
 * 并在返回前复制数组，避免调用方改到模型内部缓存。
 */
public final class LocalTextEmbedder implements TextEmbedder {

    private final EmbeddingModel model;

    public LocalTextEmbedder(EmbeddingModel model) {
        if (model == null) {
            throw new IllegalArgumentException("嵌入模型不能为空");
        }
        this.model = model;
    }

    @Override
    public float[] embed(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("要嵌入的文本不能为空");
        }
        Embedding embedding = model.embed(text).content();
        if (embedding == null) {
            throw new KnowledgeException("嵌入模型没有返回向量");
        }
        return embedding.vector().clone();
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        List<TextSegment> segments = new ArrayList<>(texts.size());
        for (String text : texts) {
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("要嵌入的文本不能为空");
            }
            segments.add(TextSegment.from(text));
        }
        List<Embedding> embeddings = model.embedAll(segments).content();
        if (embeddings == null || embeddings.size() != texts.size()) {
            throw new KnowledgeException(
                    "嵌入模型返回的向量数量和切块数量不一致："
                            + (embeddings == null ? 0 : embeddings.size())
                            + " / "
                            + texts.size());
        }
        List<float[]> vectors = new ArrayList<>(embeddings.size());
        for (Embedding embedding : embeddings) {
            vectors.add(embedding.vector().clone());
        }
        return List.copyOf(vectors);
    }
}
