package io.a1ex.rag;

import dev.langchain4j.model.embedding.onnx.bgesmallzhv15q.BgeSmallZhV15QuantizedEmbeddingModel;
import org.slf4j.LoggerFactory;

public final class BgeLocalEmbeddingProvider implements EmbeddingProvider {
    private final EmbeddingProvider fallback = new HashedLexicalVectorProvider();
    private EmbeddingProvider engine;

    @Override public synchronized float[] embed(String text) {
        try {
            if (engine == null) {
                var model = new BgeSmallZhV15QuantizedEmbeddingModel();
                engine = input -> model.embed(input).content().vector();
            }
            return engine.embed(text);
        } catch (LinkageError | RuntimeException e) {
            LoggerFactory.getLogger(getClass()).warn("BGE unavailable. Using local lexical vectors.");
            engine = fallback;
            return fallback.embed(text);
        }
    }
}
