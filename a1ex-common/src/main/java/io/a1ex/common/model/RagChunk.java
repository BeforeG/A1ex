package io.a1ex.common.model;

public record RagChunk(
        String id,
        String docId,
        int chunkIndex,
        String content,
        Integer page,
        String section,
        float[] embedding) {
}
