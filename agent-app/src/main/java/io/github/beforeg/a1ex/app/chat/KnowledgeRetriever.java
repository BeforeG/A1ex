package io.github.beforeg.a1ex.app.chat;

import io.github.beforeg.a1ex.infra.knowledge.EmbeddingIndex;
import io.github.beforeg.a1ex.infra.knowledge.TextEmbedder;
import io.github.beforeg.a1ex.infra.knowledge.VectorSearch;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 知识库检索：把用户问题变成向量，在内存索引里找最相近的几条切块，拼成注入给模型的系统提示。
 *
 * <p>相似度低于 {@link #MIN_SCORE} 的切块不算命中，宁可不注入，也不要把无关内容塞给模型——这样模型才能如实说「知识库里没有」。 检索本身不查数据库，全部在内存索引上完成。
 */
public final class KnowledgeRetriever {

    /** 每次最多取几条资料。 */
    static final int TOP_K = 5;

    /** 低于这个余弦相似度就当没有相关内容（bge-small-zh 上相关句子通常 0.55 以上）。 */
    static final double MIN_SCORE = 0.55;

    /**
     * 一条检索结果。
     *
     * @param index 编号，从 1 开始，和提示里引用的 [1]、[2] 对应
     * @param documentId 文档 id
     * @param title 文档标题
     * @param content 切块正文
     * @param score 余弦相似度
     */
    public record Snippet(
            int index, String documentId, String title, String content, double score) {}

    private final VectorSearch index;
    private final Supplier<TextEmbedder> embedder;

    public KnowledgeRetriever(VectorSearch index, Supplier<TextEmbedder> embedder) {
        this.index = index;
        this.embedder = embedder;
    }

    /**
     * 按问题检索资料。
     *
     * @param question 用户问题
     * @return 按相似度从高到低、编号从 1 开始的资料；没有相关知识时返回空列表
     */
    public List<Snippet> retrieve(String question) {
        if (question == null || question.isBlank() || index.indexedChunks() == 0) {
            return List.of();
        }
        List<EmbeddingIndex.Hit> hits = index.search(embedder.get().embed(question), TOP_K);
        List<Snippet> snippets = new ArrayList<>();
        for (EmbeddingIndex.Hit hit : hits) {
            if (hit.score() < MIN_SCORE) {
                continue;
            }
            snippets.add(
                    new Snippet(
                            snippets.size() + 1,
                            hit.documentId(),
                            hit.title(),
                            hit.content(),
                            hit.score()));
        }
        return List.copyOf(snippets);
    }

    /**
     * 把资料拼成一条系统提示：要求模型优先依据资料、标编号、资料不够时如实说明。
     *
     * @param snippets 检索结果
     * @return 系统提示正文
     */
    public String systemPrompt(List<Snippet> snippets) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("以下是用户知识库中检索到的资料。回答时请优先依据这些资料；")
                .append("如果资料不足以回答，就如实说明「知识库里没有找到相关内容」，不要编造。")
                .append("引用资料时在句末用编号标注，例如 [1]。\n\n");
        for (Snippet snippet : snippets) {
            prompt.append('[')
                    .append(snippet.index())
                    .append("] 标题：")
                    .append(snippet.title())
                    .append('\n')
                    .append(snippet.content())
                    .append("\n\n");
        }
        return prompt.toString().strip();
    }

    /**
     * 发给前端的来源列表。正文只带前 120 字，避免事件里塞太多内容。
     *
     * @param snippets 检索结果
     * @return 可直接序列化成 JSON 的列表
     */
    public static List<Map<String, Object>> sourcesPayload(List<Snippet> snippets) {
        List<Map<String, Object>> payload = new ArrayList<>(snippets.size());
        for (Snippet snippet : snippets) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", snippet.index());
            item.put("documentId", snippet.documentId());
            item.put("title", snippet.title());
            item.put("preview", preview(snippet.content()));
            item.put("score", Math.round(snippet.score() * 1000) / 1000.0);
            payload.add(item);
        }
        return List.copyOf(payload);
    }

    private static String preview(String content) {
        String flat = content.replaceAll("\\s+", " ").strip();
        return flat.length() <= 120 ? flat : flat.substring(0, 120) + "…";
    }
}
