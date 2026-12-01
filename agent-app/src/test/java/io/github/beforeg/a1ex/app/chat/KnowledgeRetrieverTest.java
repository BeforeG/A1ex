package io.github.beforeg.a1ex.app.chat;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.beforeg.a1ex.infra.knowledge.EmbeddedChunk;
import io.github.beforeg.a1ex.infra.knowledge.EmbeddingIndex;
import io.github.beforeg.a1ex.infra.knowledge.TextEmbedder;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 知识库检索：排序、相似度阈值、来源编号、提示词格式。 */
@DisplayName("知识库检索")
class KnowledgeRetrieverTest {

    private EmbeddingIndex index;
    private CountingEmbedder embedder;
    private KnowledgeRetriever retriever;

    @BeforeEach
    void setUp() {
        index = new EmbeddingIndex();
        embedder = new CountingEmbedder();
        retriever = new KnowledgeRetriever(index, () -> embedder);
    }

    private static EmbeddedChunk chunk(String content, float... vector) {
        return new EmbeddedChunk(content, vector);
    }

    @Test
    @DisplayName("按相似度返回资料，编号从 1 开始")
    void returnsSnippetsInOrder() {
        index.add("d1", "天气", List.of(chunk("晴天适合散步", 1f, 0f)));
        index.add("d2", "编程", List.of(chunk("Java 有垃圾回收", 0f, 1f)));

        List<KnowledgeRetriever.Snippet> snippets = retriever.retrieve("今天适合出门吗");

        assertThat(snippets).hasSize(1);
        assertThat(snippets.get(0).index()).isEqualTo(1);
        assertThat(snippets.get(0).title()).isEqualTo("天气");
        assertThat(snippets.get(0).content()).isEqualTo("晴天适合散步");
        assertThat(snippets.get(0).score())
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.001));
        assertThat(embedder.embedCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("相似度低于阈值的不算命中，宁可不注入")
    void filtersWeakMatches() {
        index.add("d1", "天气", List.of(chunk("晴天适合散步", 1f, 0f)));
        embedder.useVector(0f, 1f);

        List<KnowledgeRetriever.Snippet> snippets = retriever.retrieve("Java 的垃圾回收");

        assertThat(snippets).isEmpty();
    }

    @Test
    @DisplayName("最多返回 5 条，按分数从高到低")
    void limitsToTopK() {
        for (int number = 0; number < 7; number++) {
            float weight = 1f - number * 0.01f;
            index.add(
                    "d" + number,
                    "文档" + number,
                    List.of(chunk("内容" + number, weight, (float) Math.sqrt(1 - weight * weight))));
        }

        List<KnowledgeRetriever.Snippet> snippets = retriever.retrieve("问题");

        assertThat(snippets).hasSize(KnowledgeRetriever.TOP_K);
        assertThat(snippets)
                .extracting(KnowledgeRetriever.Snippet::index)
                .containsExactly(1, 2, 3, 4, 5);
        assertThat(snippets.get(0).score()).isGreaterThanOrEqualTo(snippets.get(4).score());
    }

    @Test
    @DisplayName("索引为空或问题为空时不调用模型")
    void skipsEmbeddingWhenNothingToSearch() {
        assertThat(retriever.retrieve("问题")).isEmpty();
        assertThat(embedder.embedCalls()).isZero();

        index.add("d1", "文档", List.of(chunk("内容", 1f, 0f)));
        assertThat(retriever.retrieve("  ")).isEmpty();
        assertThat(embedder.embedCalls()).isZero();
    }

    @Test
    @DisplayName("系统提示要求依据资料回答、标注编号，并带上标题和正文")
    void buildsSystemPrompt() {
        index.add("d1", "产品说明", List.of(chunk("A1ex 支持私有知识库", 1f, 0f)));
        List<KnowledgeRetriever.Snippet> snippets = retriever.retrieve("知识库");

        String prompt = retriever.systemPrompt(snippets);

        assertThat(prompt).contains("以下是用户知识库中检索到的资料");
        assertThat(prompt).contains("不要编造").contains("例如 [1]");
        assertThat(prompt).contains("[1] 标题：产品说明").contains("A1ex 支持私有知识库");
    }

    @Test
    @DisplayName("发给前端的来源只带 120 字预览，空白被压平")
    void buildsSourcesPayload() {
        String longContent = "第一行\n\n第二行 " + "很长的内容".repeat(60);
        KnowledgeRetriever.Snippet snippet =
                new KnowledgeRetriever.Snippet(1, "d1", "长文档", longContent, 0.8167);

        var payload = KnowledgeRetriever.sourcesPayload(List.of(snippet));

        assertThat(payload).hasSize(1);
        assertThat(payload.get(0)).containsEntry("index", 1);
        assertThat(payload.get(0)).containsEntry("documentId", "d1");
        assertThat(payload.get(0)).containsEntry("title", "长文档");
        assertThat(payload.get(0)).containsEntry("score", 0.817);
        String preview = (String) payload.get(0).get("preview");
        assertThat(preview).doesNotContain("\n").endsWith("…");
        assertThat(preview.length()).isLessThanOrEqualTo(121);
    }

    /** 固定向量的假嵌入：命中检查用，还记录调用次数（验证索引为空时不加载模型）。 */
    private static final class CountingEmbedder implements TextEmbedder {
        private final AtomicInteger calls = new AtomicInteger();
        private volatile float[] vector = {1f, 0f};

        void useVector(float... vector) {
            this.vector = vector;
        }

        int embedCalls() {
            return calls.get();
        }

        @Override
        public float[] embed(String text) {
            calls.incrementAndGet();
            return vector;
        }

        @Override
        public List<float[]> embedAll(List<String> texts) {
            calls.incrementAndGet();
            return texts.stream().map(text -> vector).toList();
        }
    }
}
