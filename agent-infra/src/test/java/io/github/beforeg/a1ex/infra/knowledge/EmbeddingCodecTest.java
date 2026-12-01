package io.github.beforeg.a1ex.infra.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 向量与 BLOB 的互转：数值不丢精度、固定小端、坏数据被拒绝。 */
@DisplayName("向量编解码")
class EmbeddingCodecTest {

    @Test
    @DisplayName("编码再解码得到原来的数值")
    void roundTrip() {
        float[] vector = {0.5f, -1.25f, 3.0f, 0.0f, 123.456f};

        float[] decoded = EmbeddingCodec.decode(EmbeddingCodec.encode(vector));

        assertThat(decoded).containsExactly(vector);
    }

    @Test
    @DisplayName("按小端字节存：1.0f 是 00 00 80 3F")
    void encodesLittleEndian() {
        byte[] bytes = EmbeddingCodec.encode(new float[] {1.0f});

        assertThat(bytes).containsExactly((byte) 0x00, (byte) 0x00, (byte) 0x80, (byte) 0x3F);
    }

    @Test
    @DisplayName("空向量、空字节被拒绝")
    void rejectsEmpty() {
        assertThatThrownBy(() -> EmbeddingCodec.encode(new float[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmbeddingCodec.encode(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmbeddingCodec.decode(new byte[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmbeddingCodec.decode(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("字节数不是 4 的倍数时拒绝解码")
    void rejectsUnalignedBytes() {
        assertThatThrownBy(() -> EmbeddingCodec.decode(new byte[] {1, 2, 3}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不是 4 的倍数");
    }

    @Test
    @DisplayName("NaN 和无穷大不能入库")
    void rejectsNonFiniteValues() {
        assertThatThrownBy(() -> EmbeddingCodec.encode(new float[] {Float.NaN}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NaN");
        assertThatThrownBy(() -> EmbeddingCodec.encode(new float[] {Float.POSITIVE_INFINITY}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NaN");
    }
}
