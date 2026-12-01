package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 内存向量索引：余弦相似度排序、按文档删除、维度校验。 */
@DisplayName("向量索引")
class EmbeddingIndexTest {

    private static EmbeddedChunk chunk(String content, float... vector) {
        return new EmbeddedChunk(content, vector);
    }

    @Test
    @DisplayName("检索按相似度从高到低排序，只取前 K 条")
    void searchReturnsMostSimilarFirst() {
        EmbeddingIndex index = new EmbeddingIndex();
        index.add("doc-a", "文档甲", List.of(chunk("横向", 1f, 0f), chunk("竖向", 0f, 1f)));
        index.add("doc-b", "文档乙", List.of(chunk("斜向", 1f, 1f)));

        List<EmbeddingIndex.Hit> hits = index.search(new float[] {1f, 0f}, 2);

        assertThat(hits).hasSize(2);
        assertThat(hits.get(0).content()).isEqualTo("横向");
        assertThat(hits.get(0).score()).isCloseTo(1.0, within(1e-6));
        assertThat(hits).extracting(EmbeddingIndex.Hit::content).contains("斜向");
        assertThat(hits.get(1).documentId()).isEqualTo("doc-b");
    }

    @Test
    @DisplayName("向量长度不影响相似度，方向相同就是 1 分")
    void normalizesVectors() {
        EmbeddingIndex index = new EmbeddingIndex();
        index.add("doc", "文档", List.of(chunk("长向量", 5f, 0f)));

        List<EmbeddingIndex.Hit> hits = index.search(new float[] {0.01f, 0f}, 1);

        assertThat(hits.get(0).score()).isCloseTo(1.0, within(1e-6));
    }

    @Test
    @DisplayName("空索引检索返回空列表")
    void emptyIndexReturnsNothing() {
        EmbeddingIndex index = new EmbeddingIndex();

        assertThat(index.search(new float[] {1f, 0f}, 5)).isEmpty();
        assertThat(index.size()).isZero();
        assertThat(index.dimension()).isEqualTo(-1);
    }

    @Test
    @DisplayName("删除文档后检索不到它的切块")
    void removedDocumentIsNotSearchable() {
        EmbeddingIndex index = new EmbeddingIndex();
        index.add("doc-a", "要删的", List.of(chunk("内容 A", 1f, 0f)));
        index.add("doc-b", "留下的", List.of(chunk("内容 B", 0f, 1f)));

        int removed = index.removeDocument("doc-a");

        assertThat(removed).isEqualTo(1);
        assertThat(index.size()).isEqualTo(1);
        assertThat(index.search(new float[] {1f, 0f}, 5))
                .extracting(EmbeddingIndex.Hit::content)
                .containsExactly("内容 B");
    }

    @Test
    @DisplayName("重复加入同一文档会替换旧切块，不会重复计数")
    void addingSameDocumentReplacesChunks() {
        EmbeddingIndex index = new EmbeddingIndex();
        index.add("doc", "文档", List.of(chunk("旧一", 1f, 0f), chunk("旧二", 0f, 1f)));

        index.add("doc", "文档", List.of(chunk("新", 1f, 0f)));

        assertThat(index.size()).isEqualTo(1);
        assertThat(index.search(new float[] {1f, 0f}, 5))
                .extracting(EmbeddingIndex.Hit::content)
                .containsExactly("新");
    }

    @Test
    @DisplayName("维度不一致的向量不能混入同一索引")
    void rejectsDimensionMismatch() {
        EmbeddingIndex index = new EmbeddingIndex();
        index.add("doc", "文档", List.of(chunk("两维", 1f, 0f)));

        assertThatThrownBy(() -> index.add("doc-2", "另一篇", List.of(chunk("三维", 1f, 0f, 0f))))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("维度不一致");
        assertThatThrownBy(() -> index.search(new float[] {1f, 0f, 0f}, 1))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("维度不一致");
    }

    @Test
    @DisplayName("零向量无法算方向，拒绝入索引")
    void rejectsZeroVector() {
        EmbeddingIndex index = new EmbeddingIndex();

        assertThatThrownBy(() -> index.add("doc", "文档", List.of(chunk("零", 0f, 0f))))
                .isInstanceOf(KnowledgeException.class)
                .hasMessageContaining("零向量");
    }

    @Test
    @DisplayName("topK 必须大于 0，空切块列表不能入索引")
    void rejectsInvalidArguments() {
        EmbeddingIndex index = new EmbeddingIndex();

        assertThatThrownBy(() -> index.search(new float[] {1f}, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.add("doc", "文档", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index.search(new float[] {Float.NaN}, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
