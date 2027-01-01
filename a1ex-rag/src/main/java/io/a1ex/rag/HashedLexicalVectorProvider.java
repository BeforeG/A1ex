package io.a1ex.rag;

import io.a1ex.common.util.LexicalVectors;

public final class HashedLexicalVectorProvider implements EmbeddingProvider {
    @Override public float[] embed(String text) { return LexicalVectors.embed(text); }
}
