package io.a1ex.rag;

@FunctionalInterface
public interface EmbeddingProvider {
    default String engineName() { return "hashed"; }

    float[] embed(String text);
}
