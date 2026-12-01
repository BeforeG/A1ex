package io.github.beforeg.a1ex.infra.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.tika.Tika;

/**
 * 用 Apache Tika 把文档解析成纯文本。
 *
 * <p>格式由扩展名决定（Tika 也会自己探测内容，这里先按扩展名过滤，避免用户把图片改成 .txt 混进来）。 文件太大、解析失败、解析不出文字都会抛 {@link
 * KnowledgeException}，由导入流程记成该文件的失败原因， 不影响同一批里的其它文件。
 */
public final class DocumentTextParser {

    /** 单个文件大小上限。 */
    public static final long MAX_FILE_BYTES = 50L * 1024 * 1024;

    private static final Pattern MARKDOWN_HEADING = Pattern.compile("(?m)^#{1,6}\\s+(.+)$");

    private final Tika tika = new Tika();

    /** 解析结果。 */
    public record ParsedDocument(String title, String text, DocumentFormat format) {}

    /**
     * 解析一个文件。
     *
     * @throws KnowledgeException 文件太大、不是文本、解析失败或没有文字
     */
    public ParsedDocument parse(Path file, DocumentFormat format) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(format, "format");
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            throw new KnowledgeException("读不到文件大小：" + file.getFileName(), e);
        }
        if (size > MAX_FILE_BYTES) {
            throw new KnowledgeException("文件太大（" + (size / 1024 / 1024) + " MB），单文件上限 50 MB");
        }
        String text;
        try (InputStream input = Files.newInputStream(file)) {
            text = tika.parseToString(input);
        } catch (IOException | org.apache.tika.exception.TikaException e) {
            throw new KnowledgeException("解析失败（文件可能已损坏）：" + file.getFileName(), e);
        } catch (RuntimeException e) {
            throw new KnowledgeException("解析失败（文件可能已损坏）：" + file.getFileName(), e);
        }
        if (text == null || text.isBlank()) {
            throw new KnowledgeException("没有解析出文字（可能是扫描件或空文件）：" + file.getFileName());
        }
        return new ParsedDocument(titleOf(file, format, text), text.strip(), format);
    }

    /** 标题：Markdown 取第一个标题，其它用文件名（去掉扩展名）。 */
    static String titleOf(Path file, DocumentFormat format, String text) {
        String fileName = file.getFileName().toString();
        if (format == DocumentFormat.MARKDOWN) {
            Matcher matcher = MARKDOWN_HEADING.matcher(text);
            if (matcher.find()) {
                String heading = matcher.group(1).strip();
                if (!heading.isEmpty()) {
                    return heading.length() <= 100 ? heading : heading.substring(0, 100);
                }
            }
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return base.isBlank() ? fileName.toLowerCase(Locale.ROOT) : base;
    }
}
