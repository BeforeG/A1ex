package io.a1ex.common.model;

public record RagCitation(
        String docId,
        String docName,
        int chunkIndex,
        double score,
        String snippet,
        Integer page,
        String section) {
    public RagCitation(String docId, String docName, int chunkIndex, double score, String snippet) {
        this(docId, docName, chunkIndex, score, snippet, null, null);
    }
}
