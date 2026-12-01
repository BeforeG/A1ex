package io.github.beforeg.a1ex.infra.knowledge;

import java.util.Locale;
import java.util.Optional;

/** 知识库支持的文档格式（与 {@code document.format} 的取值一致）。 */
public enum DocumentFormat {
    TXT("txt"),
    MARKDOWN("markdown"),
    PDF("pdf"),
    DOCX("docx");

    private final String code;

    DocumentFormat(String code) {
        this.code = code;
    }

    /** 落库用的格式字符串。 */
    public String code() {
        return code;
    }

    /** 按文件扩展名判断格式；不支持时返回空。 */
    public static Optional<DocumentFormat> fromFileName(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return Optional.empty();
        }
        String extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (extension) {
            case "txt" -> Optional.of(TXT);
            case "md", "markdown" -> Optional.of(MARKDOWN);
            case "pdf" -> Optional.of(PDF);
            case "docx" -> Optional.of(DOCX);
            default -> Optional.empty();
        };
    }

    /** 支持的扩展名，用在错误提示里。 */
    public static String supportedExtensions() {
        return "txt、md、pdf、docx";
    }
}
