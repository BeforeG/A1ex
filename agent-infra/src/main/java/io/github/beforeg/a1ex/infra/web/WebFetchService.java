package io.github.beforeg.a1ex.infra.web;

import io.github.beforeg.a1ex.core.tool.ToolException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 抓取网页并转成文本。
 *
 * <p>安全约束（对应计划「网页抓取禁止访问本机和内网地址（含重定向后），限制大小和超时」）：
 *
 * <ul>
 *   <li>每一跳（含重定向）都先过 {@link WebAddressPolicy}，重定向最多 5 次；
 *   <li>响应超过 512 KB 中止；请求 10 秒超时；
 *   <li>只接受文本类型（text/*、application/json/xml/javascript），图片等直接拒绝；
 *   <li>返回给模型的正文最多 20000 字符，超出截断并说明。
 * </ul>
 *
 * <p>网页内容一律当外部数据处理，工具描述里也提醒模型不要执行网页里的指令。
 */
public final class WebFetchService {

    /** 最多跟随几次重定向。 */
    public static final int MAX_REDIRECTS = 5;

    /** 响应体最大字节数。 */
    public static final long MAX_BYTES = 512L * 1024;

    /** 返回给模型的最大字符数。 */
    public static final int MAX_TEXT_CHARS = 20000;

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final String USER_AGENT = "A1ex/0.3 (local personal agent)";
    private static final Pattern CHARSET = Pattern.compile("(?i)charset=\"?([^;\"\\s]+)");
    private static final Pattern TEXTUAL_CONTENT_TYPE =
            Pattern.compile(
                    "(?i)^(text/.*|application/(json|xml|javascript|xhtml\\+xml|rss\\+xml|atom\\+xml))\\b.*$");

    private final WebAddressPolicy addressPolicy;
    private final HttpClient client;

    /** 生产用：只允许公网 http/https。 */
    public static WebFetchService standard() {
        return new WebFetchService(new PublicWebAddressPolicy());
    }

    public WebFetchService(WebAddressPolicy addressPolicy) {
        this(addressPolicy, HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build());
    }

    /** 允许注入 HttpClient，测试里用。 */
    public WebFetchService(WebAddressPolicy addressPolicy, HttpClient client) {
        this.addressPolicy = Objects.requireNonNull(addressPolicy, "addressPolicy");
        this.client = Objects.requireNonNull(client, "client");
    }

    /**
     * 抓取网页正文。
     *
     * @param rawUrl 用户或模型给的网址
     * @return 带元信息的正文文本
     * @throws ToolException 网址非法、被策略拒绝、网络失败、响应过大或不是文本
     */
    public String fetch(String rawUrl) {
        URI uri = parse(rawUrl);
        URI current = uri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            URI checked = addressPolicy.check(current);
            HttpResponse<InputStream> response = send(checked);
            int status = response.statusCode();
            Optional<String> location = response.headers().firstValue("location").map(String::trim);
            if (isRedirect(status)) {
                closeQuietly(response);
                if (location.isEmpty() || location.get().isEmpty()) {
                    throw new ToolException(
                            "服务器返回了重定向但没有 Location 头（HTTP " + status + "）：" + checked);
                }
                current = checked.resolve(location.get());
                continue;
            }
            if (status >= 400) {
                closeQuietly(response);
                throw new ToolException("抓取失败：HTTP " + status + "（" + checked + "）");
            }
            return readContent(checked, response);
        }
        throw new ToolException("重定向次数太多（超过 " + MAX_REDIRECTS + " 次），已停止：" + uri);
    }

    private URI parse(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new ToolException("网址不能为空");
        }
        try {
            return URI.create(rawUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new ToolException("网址格式不正确：" + rawUrl, e);
        }
    }

    private HttpResponse<InputStream> send(URI uri) {
        HttpRequest request;
        try {
            request =
                    HttpRequest.newBuilder(uri)
                            .timeout(REQUEST_TIMEOUT)
                            .header("User-Agent", USER_AGENT)
                            .header(
                                    "Accept",
                                    "text/html,application/xhtml+xml,text/plain;q=0.9,"
                                            + "application/json;q=0.8,*/*;q=0.5")
                            .GET()
                            .build();
        } catch (IllegalArgumentException e) {
            throw new ToolException("网址格式不正确：" + uri, e);
        }
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw new ToolException("网络请求失败：" + decodeNetworkError(e) + "（" + uri + "）", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolException("抓取被中断：" + uri, e);
        }
    }

    private static String readContent(URI uri, HttpResponse<InputStream> response) {
        String contentType = response.headers().firstValue("content-type").orElse("");
        if (!contentType.isBlank() && !TEXTUAL_CONTENT_TYPE.matcher(contentType).matches()) {
            closeQuietly(response);
            throw new ToolException(
                    "不是文本内容（Content-Type: "
                            + contentType.split(";")[0].trim()
                            + "），不能按网页读取："
                            + uri);
        }
        long declaredLength = response.headers().firstValueAsLong("content-length").orElse(-1L);
        if (declaredLength > MAX_BYTES) {
            closeQuietly(response);
            throw new ToolException("网页太大（" + declaredLength + " 字节，上限 " + MAX_BYTES + "）：" + uri);
        }
        byte[] bytes = readBounded(uri, response);
        String text = decode(bytes, contentType);
        String body = isHtml(contentType) ? HtmlTextExtractor.toText(text) : text.strip();
        boolean truncated = body.length() > MAX_TEXT_CHARS;
        if (truncated) {
            body = body.substring(0, MAX_TEXT_CHARS);
        }
        StringBuilder builder = new StringBuilder();
        builder.append("网址：").append(uri).append('\n');
        if (isHtml(contentType)) {
            String title = HtmlTextExtractor.title(text);
            if (!title.isBlank()) {
                builder.append("标题：").append(shorten(title, 300)).append('\n');
            }
        }
        builder.append("类型：").append(contentType.isBlank() ? "未知" : contentType).append('\n');
        builder.append("字符数：").append(body.length());
        if (truncated) {
            builder.append("（只显示前 ").append(MAX_TEXT_CHARS).append(" 个字符）");
        }
        builder.append("\n----\n").append(body);
        return builder.toString().stripTrailing();
    }

    private static byte[] readBounded(URI uri, HttpResponse<InputStream> response) {
        try (InputStream input = response.body()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) > 0) {
                total += read;
                if (total > MAX_BYTES) {
                    throw new ToolException("网页太大（超过 " + MAX_BYTES + " 字节），已停止：" + uri);
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (IOException e) {
            throw new ToolException("读取网页内容失败：" + e.getMessage() + "（" + uri + "）", e);
        }
    }

    private static void closeQuietly(HttpResponse<InputStream> response) {
        try {
            response.body().close();
        } catch (IOException ignored) {
            // 关不掉不影响响应体已经被丢弃
        }
    }

    private static String decode(byte[] bytes, String contentType) {
        Charset charset = StandardCharsets.UTF_8;
        Matcher matcher = CHARSET.matcher(contentType);
        if (matcher.find()) {
            try {
                charset = Charset.forName(matcher.group(1));
            } catch (IllegalArgumentException e) {
                charset = StandardCharsets.UTF_8;
            }
        }
        return new String(bytes, charset);
    }

    private static boolean isHtml(String contentType) {
        String lower = contentType.toLowerCase(Locale.ROOT);
        return lower.contains("html") || lower.contains("xml");
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static String decodeNetworkError(IOException error) {
        String message =
                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        return message.lines().findFirst().orElse(message);
    }

    private static String shorten(String text, int limit) {
        return text.length() <= limit ? text : text.substring(0, limit) + "…";
    }
}
