package io.a1ex.rag;

import io.a1ex.common.error.ValidationException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import javax.xml.stream.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipInputStream;

public final class DocumentParser {
    public static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int MAX_TEXT = 2_000_000;
    private static final Set<String> TYPES = Set.of("txt", "md", "json", "yml", "yaml", "xml", "csv", "java",
            "ts", "tsx", "js", "jsx", "py", "css", "html", "htm", "pdf", "docx", "sql", "kt", "go", "rs", "c", "cpp");
    public record Page(int number, String content) {}

    private static String extension(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean supports(String name) {
        return name != null && name.contains(".") && TYPES.contains(extension(name));
    }

    public static String mediaType(String name) {
        return switch (extension(name)) {
            case "pdf" -> "application/pdf";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "html", "htm" -> "text/html";
            case "md" -> "text/markdown";
            case "json" -> "application/json";
            default -> "text/plain";
        };
    }

    public List<Page> parse(String name, byte[] bytes) {
        if (!supports(name) || bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw new ValidationException("Unsupported, empty or oversized file");
        }
        try {
            var pages = switch (extension(name)) {
                case "pdf" -> pdf(bytes);
                case "docx" -> List.of(new Page(1, docx(bytes)));
                case "htm", "html" -> {
                    var html = Jsoup.parse(new ByteArrayInputStream(bytes), null, "");
                    html.select("script,style,noscript").remove();
                    yield List.of(new Page(1, html.text()));
                }
                default -> List.of(new Page(1, new String(bytes, StandardCharsets.UTF_8)));
            };
            if (pages.stream().allMatch(p -> p.content().isBlank())
                    || pages.stream().mapToInt(p -> p.content().length()).sum() > MAX_TEXT) throw new IOException();
            return pages;
        } catch (IOException | XMLStreamException | RuntimeException e) {
            throw new ValidationException("Document unreadable, empty or over extraction limits");
        }
    }

    private List<Page> pdf(byte[] bytes) throws IOException {
        var pages = new ArrayList<Page>();
        try (var doc = Loader.loadPDF(bytes)) {
            if (doc.getNumberOfPages() > 500) throw new IOException();
            var stripper = new PDFTextStripper();
            int remaining = MAX_TEXT;
            for (int i = 1; i <= doc.getNumberOfPages(); i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                String text = stripper.getText(doc);
                remaining -= text.length();
                if (remaining < 0) throw new IOException();
                pages.add(new Page(i, text));
            }
        }
        return pages;
    }

    private String docx(byte[] bytes) throws IOException, XMLStreamException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            int remaining = MAX_BYTES;
            int entries = 0;
            byte[] buffer = new byte[8192];
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++entries > 2048) throw new IOException();
                boolean document = "word/document.xml".equals(entry.getName());
                var xml = new ByteArrayOutputStream();
                for (int n; (n = zip.read(buffer)) >= 0;) {
                    remaining -= n;
                    if (remaining < 0) throw new IOException();
                    if (document) xml.write(buffer, 0, n);
                }
                if (document) return wordText(xml.toByteArray());
            }
            throw new IOException();
        }
    }

    private String wordText(byte[] xml) throws XMLStreamException {
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
        var text = new StringBuilder();
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE) {
                    throw new XMLStreamException("DTD forbidden");
                }
                if (event == XMLStreamConstants.START_ELEMENT) {
                    switch (reader.getLocalName()) {
                        case "t" -> text.append(reader.getElementText());
                        case "tab" -> text.append('\t');
                        case "br" -> text.append('\n');
                    }
                }
                if (event == XMLStreamConstants.END_ELEMENT && reader.getLocalName().equals("p")) text.append('\n');
            }
            return text.toString();
        } finally {
            reader.close();
        }
    }
}
