package io.github.beforeg.a1ex.infra.web;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 HTML 尽量变成可读文本。
 *
 * <p>没有引入 HTML 解析库：首版只需要「去掉标签、保留段落、解开常见转义」，正则够用，代价是复杂页面可能留少量空白。 网页内容是外部数据，抓下来只当资料，不执行任何东西。
 */
public final class HtmlTextExtractor {

    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern SCRIPT_OR_STYLE =
            Pattern.compile("(?is)<(script|style|noscript|template|svg)\\b[^>]*>.*?</\\1\\s*>");
    private static final Pattern TITLE = Pattern.compile("(?is)<title\\b[^>]*>(.*?)</title\\s*>");
    private static final Pattern BLOCK_TAGS =
            Pattern.compile(
                    "(?i)</?(p|div|li|tr|br|h[1-6]|section|article|header|footer|ul|ol|table|blockquote)\\b[^>]*>");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern INLINE_SPACES = Pattern.compile("[\\t\\x0B\\f\\r ]+");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");
    private static final Pattern ENTITY =
            Pattern.compile("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,9});");

    private static final Map<String, String> NAMED_ENTITIES =
            Map.ofEntries(
                    Map.entry("nbsp", " "),
                    Map.entry("amp", "&"),
                    Map.entry("lt", "<"),
                    Map.entry("gt", ">"),
                    Map.entry("quot", "\""),
                    Map.entry("apos", "'"),
                    Map.entry("copy", "©"),
                    Map.entry("reg", "®"),
                    Map.entry("trade", "™"),
                    Map.entry("hellip", "…"),
                    Map.entry("mdash", "—"),
                    Map.entry("ndash", "–"),
                    Map.entry("ldquo", "“"),
                    Map.entry("rdquo", "”"),
                    Map.entry("lsquo", "‘"),
                    Map.entry("rsquo", "’"),
                    Map.entry("middot", "·"),
                    Map.entry("times", "×"),
                    Map.entry("divide", "÷"),
                    Map.entry("deg", "°"),
                    Map.entry("bull", "•"));

    private HtmlTextExtractor() {}

    /** 网页标题（没有就返回空串）。 */
    public static String title(String html) {
        if (html == null) {
            return "";
        }
        Matcher matcher = TITLE.matcher(html);
        if (!matcher.find()) {
            return "";
        }
        String text = TAG.matcher(matcher.group(1)).replaceAll("");
        return decodeEntities(text).strip();
    }

    /** 正文文本：去掉注释、脚本、样式与标签，块级标签换行，合并多余空白。 */
    public static String toText(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String text = COMMENT.matcher(html).replaceAll(" ");
        text = SCRIPT_OR_STYLE.matcher(text).replaceAll(" ");
        text = BLOCK_TAGS.matcher(text).replaceAll("\n");
        text = TAG.matcher(text).replaceAll("");
        text = decodeEntities(text);
        text = INLINE_SPACES.matcher(text).replaceAll(" ");
        text = BLANK_LINES.matcher(text).replaceAll("\n\n");
        return text.strip();
    }

    static String decodeEntities(String text) {
        Matcher matcher = ENTITY.matcher(text);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String entity = matcher.group(1);
            String replacement = NAMED_ENTITIES.get(entity.toLowerCase(Locale.ROOT));
            if (replacement == null) {
                replacement = decodeNumeric(entity);
            }
            matcher.appendReplacement(
                    builder,
                    Matcher.quoteReplacement(replacement == null ? matcher.group() : replacement));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    private static String decodeNumeric(String entity) {
        try {
            int codePoint;
            if (entity.startsWith("#x") || entity.startsWith("#X")) {
                codePoint = Integer.parseInt(entity.substring(2), 16);
            } else if (entity.startsWith("#")) {
                codePoint = Integer.parseInt(entity.substring(1));
            } else {
                return null;
            }
            if (codePoint <= 0 || codePoint > Character.MAX_CODE_POINT) {
                return null;
            }
            return new String(Character.toChars(codePoint));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
