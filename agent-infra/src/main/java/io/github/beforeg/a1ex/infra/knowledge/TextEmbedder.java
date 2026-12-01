package io.github.beforeg.a1ex.infra.knowledge;

import java.util.List;

/**
 * 把文本变成向量。生产环境用本地 bge 模型实现（{@link LocalTextEmbedder}），测试可以换成确定性的假实现。
 *
 * <p>之所以不直接在业务代码里用 LangChain4j 的 {@code EmbeddingModel}，是为了让导入流程和检索只依赖这两个方法， 单元测试不必加载 100MB 的 ONNX
 * 模型。
 */
public interface TextEmbedder {

    /**
     * 单条文本转向量（检索时给问题算向量）。
     *
     * @param text 非空文本
     * @return 向量
     */
    float[] embed(String text);

    /**
     * 批量文本转向量（导入时给切块算向量）。
     *
     * @param texts 文本列表，可以为空
     * @return 与输入顺序一一对应的向量
     */
    List<float[]> embedAll(List<String> texts);
}
