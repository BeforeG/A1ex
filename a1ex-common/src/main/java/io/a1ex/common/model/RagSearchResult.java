package io.a1ex.common.model;

public record RagSearchResult(
        RagChunk chunk,
        String docName,
        String sourcePath,
        double score,
        double vectorScore,
        double ftsScore) {
}
