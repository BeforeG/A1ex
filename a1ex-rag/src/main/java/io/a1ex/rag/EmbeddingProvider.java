package io.a1ex.rag;

@FunctionalInterface
public interface EmbeddingProvider {
    float[] embed(String text);
}
