package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.langchain4j.model.embedding.onnx.bgesmallzhv15q.BgeSmallZhV15QuantizedEmbeddingModel;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实本地模型冒烟：不联网、不调外部接口，验证 jar 里的 bge-small-zh-v1.5 量化模型能加载并给出语义合理的向量。
 *
 * <p>第一次加载 ONNX 模型要 1~3 秒，只在这里做一次。
 */
@DisplayName("本地嵌入模型")
class LocalTextEmbedderTest {

    /** bge-small-zh-v1.5 的向量维度。 */
    private static final int DIMENSION = 512;

    private static LocalTextEmbedder embedder;

    @BeforeAll
    static void loadModel() {
        embedder = new LocalTextEmbedder(new BgeSmallZhV15QuantizedEmbeddingModel());
    }

    @Test
    @DisplayName("模型能加载，输出 512 维向量")
    void embedsText() {
        float[] vector = embedder.embed("知识库里的第一段内容");

        assertThat(vector).hasSize(DIMENSION);
        assertThat(vector)
                .doesNotContain(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY);
    }

    @Test
    @DisplayName("同一段文本两次得到相同向量")
    void deterministic() {
        assertThat(embedder.embed("重复的文本")).containsExactly(embedder.embed("重复的文本"));
    }

    @Test
    @DisplayName("意思相近的句子比不相关的句子更接近")
    void capturesMeaning() {
        float[] weather = embedder.embed("今天天气很好，适合出门散步");
        float[] sunny = embedder.embed("外面阳光明媚，非常适合出去走走");
        float[] java = embedder.embed("Java 的垃圾回收器会定期清理无用对象");

        double related = cosine(weather, sunny);
        double unrelated = cosine(weather, java);

        assertThat(related).isGreaterThan(unrelated);
        assertThat(related).isGreaterThan(0.5);
    }

    @Test
    @DisplayName("批量嵌入的顺序和数量与输入一致")
    void embedsBatch() {
        List<String> texts = List.of("第一段", "第二段", "第三段");

        List<float[]> vectors = embedder.embedAll(texts);

        assertThat(vectors).hasSize(3);
        assertThat(vectors.get(0)).containsExactly(embedder.embed("第一段"));
        assertThat(vectors.get(2)).containsExactly(embedder.embed("第三段"));
        assertThat(embedder.embedAll(List.of())).isEmpty();
    }

    @Test
    @DisplayName("空文本和空模型被拒绝")
    void rejectsInvalidInput() {
        assertThatThrownBy(() -> embedder.embed("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocalTextEmbedder(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static double cosine(float[] left, float[] right) {
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int index = 0; index < left.length; index++) {
            dot += (double) left[index] * right[index];
            leftNorm += (double) left[index] * left[index];
            rightNorm += (double) right[index] * right[index];
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}
