package io.github.beforeg.a1ex.infra.knowledge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 向量与 BLOB 的互转。
 *
 * <p>SQLite 没有浮点数组类型，所以向量按小端 32 位浮点序列存进 {@code chunk.embedding}。 固定小端是为了换机器、换 JVM 之后读出来的数值不变；每 4
 * 字节一个数，空向量直接失败。
 */
final class EmbeddingCodec {

    /** 一个浮点数占的字节数。 */
    private static final int FLOAT_BYTES = Float.BYTES;

    private EmbeddingCodec() {}

    /**
     * 向量转字节。
     *
     * @param vector 向量，不能为空
     * @return 小端字节数组
     */
    static byte[] encode(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("向量不能为空");
        }
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * FLOAT_BYTES);
        buffer.order(ByteOrder.LITTLE_ENDIAN);
        for (float value : vector) {
            if (Float.isNaN(value) || Float.isInfinite(value)) {
                throw new IllegalArgumentException("向量里不能有 NaN 或无穷大");
            }
            buffer.putFloat(value);
        }
        return buffer.array();
    }

    /**
     * 字节转向量。
     *
     * @param bytes 小端字节数组，长度必须是 4 的倍数
     * @return 向量
     */
    static float[] decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("向量字节不能为空");
        }
        if (bytes.length % FLOAT_BYTES != 0) {
            throw new IllegalArgumentException("向量字节长度不是 4 的倍数：" + bytes.length);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        buffer.order(ByteOrder.LITTLE_ENDIAN);
        float[] vector = new float[bytes.length / FLOAT_BYTES];
        for (int index = 0; index < vector.length; index++) {
            vector[index] = buffer.getFloat();
        }
        return vector;
    }
}
