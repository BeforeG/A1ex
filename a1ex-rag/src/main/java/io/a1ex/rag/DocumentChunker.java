package io.a1ex.rag;

import java.util.*;

public final class DocumentChunker {
    public record Chunk(String content, int page, String section) {}
    private final int size;
    private final int overlap;

    public DocumentChunker() { this(650, 100); }

    public DocumentChunker(int size, int overlap) {
        if (size < 8 || overlap < 0 || overlap >= size - 1) throw new IllegalArgumentException();
        this.size = size;
        this.overlap = overlap;
    }

    public List<Chunk> split(List<DocumentParser.Page> pages) {
        var chunks = new ArrayList<Chunk>();
        for (var page : pages) {
            String section = null;
            String fence = null;
            var block = new StringBuilder();
            for (String line : page.content().lines().toList()) {
                String stripped = line.stripLeading();
                if (fence == null && stripped.matches("#{1,6}\\s+.*")) {
                    flush(chunks, page.number(), section, block);
                    section = stripped.replaceFirst("^#+\\s+", "");
                }
                if (fence == null && (stripped.startsWith("```") || stripped.startsWith("~~~"))) {
                    flush(chunks, page.number(), section, block);
                    fence = stripped.substring(0, 3);
                    block.append(line).append('\n');
                    continue;
                }
                block.append(line).append('\n');
                if (fence != null && stripped.startsWith(fence)) {
                    fence = null;
                    flush(chunks, page.number(), section, block);
                } else if (fence == null && line.isBlank() && block.length() >= size / 2) {
                    flush(chunks, page.number(), section, block);
                }
            }
            flush(chunks, page.number(), section, block);
        }
        return chunks;
    }

    private void flush(List<Chunk> chunks, int page, String section, StringBuilder block) {
        String text = block.toString().strip();
        block.setLength(0);
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + size);
            if (end < text.length()) {
                int line = text.lastIndexOf('\n', end);
                if (line > start + Math.max(size / 2, overlap + 1)) end = line;
                if (Character.isLowSurrogate(text.charAt(end))) end--;
            }
            String slice = text.substring(start, end).strip();
            if (!slice.isEmpty()) chunks.add(new Chunk(slice, page, section));
            if (end == text.length()) break;
            start = end - overlap;
            if (Character.isLowSurrogate(text.charAt(start))) start++;
        }
    }
}
