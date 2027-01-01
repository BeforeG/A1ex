package io.a1ex.common.model;

public record RagCitation(
        String docId,
        String docName,
        int chunkIndex,
        double score,
        String snippet) {
}
