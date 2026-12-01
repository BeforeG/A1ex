package io.github.beforeg.a1ex.infra.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 把正文切成约 400 字的小块。
 *
 * <p>优先按空行分段，再把小段合并到不超过 {@link #CHUNK_SIZE}；单段太长时按句号/问号/叹号等断句，
 * 单句仍然太长才硬切。这样检索时一块大致就是一个语义单元，不会把一句话拆到两个块里。
 */
public final class TextChunker {

    /** 每块的最大字符数。 */
    public static final int CHUNK_SIZE = 400;

    /** 句子边界：中文句号/问号/叹号/分号与英文句点、问号、叹号。 */
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[。！？!?；;])");

    /** 切块。 */
    public List<String> chunk(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String paragraph : normalized.split("\n{2,}")) {
            String block = paragraph.strip();
            if (block.isEmpty()) {
                continue;
            }
            for (String piece : splitBlock(block)) {
                append(chunks, current, piece);
            }
        }
        flush(chunks, current);
        return List.copyOf(chunks);
    }

    private static List<String> splitBlock(String block) {
        if (block.length() <= CHUNK_SIZE) {
            return List.of(block);
        }
        List<String> pieces = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String sentence : SENTENCE_BOUNDARY.split(block)) {
            String piece = sentence.strip();
            if (piece.isEmpty()) {
                continue;
            }
            if (piece.length() > CHUNK_SIZE) {
                // 断句后还是太长（例如没有标点的大段），按 CHUNK_SIZE 硬切
                for (int start = 0; start < piece.length(); start += CHUNK_SIZE) {
                    String slice =
                            piece.substring(start, Math.min(piece.length(), start + CHUNK_SIZE));
                    pieces.add(slice);
                }
                current.setLength(0);
                continue;
            }
            if (current.length() > 0 && current.length() + piece.length() > CHUNK_SIZE) {
                pieces.add(current.toString());
                current.setLength(0);
            }
            current.append(piece);
        }
        if (current.length() > 0) {
            pieces.add(current.toString());
        }
        return pieces;
    }

    private static void append(List<String> chunks, StringBuilder current, String piece) {
        if (current.length() > 0 && current.length() + 1 + piece.length() > CHUNK_SIZE) {
            flush(chunks, current);
        }
        if (current.length() > 0) {
            current.append('\n');
        }
        current.append(piece);
    }

    private static void flush(List<String> chunks, StringBuilder current) {
        if (current.length() > 0) {
            chunks.add(current.toString().strip());
            current.setLength(0);
        }
    }
}
