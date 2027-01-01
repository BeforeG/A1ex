package io.a1ex.rag;

import dev.langchain4j.model.embedding.onnx.bgesmallzhv15q.BgeSmallZhV15QuantizedEmbeddingModel;
import org.slf4j.LoggerFactory;
import java.util.function.Supplier;

public final class BgeLocalEmbeddingProvider implements EmbeddingProvider {
    private final EmbeddingProvider fallback = new HashedLexicalVectorProvider();
    private final Supplier<EmbeddingProvider> loader;
    private volatile EmbeddingProvider engine;

    public BgeLocalEmbeddingProvider() {
        this(() -> {
            var model = new BgeSmallZhV15QuantizedEmbeddingModel();
            return input -> model.embed(input).content().vector();
        });
    }

    BgeLocalEmbeddingProvider(Supplier<EmbeddingProvider> loader) {
        this.loader = loader;
    }

    @Override public String engineName() {
        return engine == fallback ? fallback.engineName() : "bge-small-zh-v1.5-q";
    }

    @Override public synchronized float[] embed(String text) {
        try {
            if (engine == null) engine = loader.get();
            return engine.embed(text);
        } catch (LinkageError | RuntimeException e) {
            LoggerFactory.getLogger(getClass()).warn("BGE unavailable ({}). Using local lexical vectors.",
                    e.getClass().getSimpleName());
            engine = fallback;
            return fallback.embed(text);
        }
    }
}
