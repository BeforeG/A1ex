package io.a1ex.tools;

import com.fasterxml.jackson.databind.JsonNode;
import io.a1ex.common.error.ValidationException;
import io.a1ex.common.util.JsonCodec;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.regex.Pattern;
import org.jsoup.nodes.Document;

public final class PriceExtractor {
    @FunctionalInterface
    public interface PageLoader {
        Document load(String url) throws IOException;
    }

    public record Result(BigDecimal price, String extractedFrom) {}

    private static final String AMOUNT = "(?:[0-9]{1,3}(?:,[0-9]{3}){1,5}|[0-9]{1,18})(?:\\.[0-9]{1,8})?";
    private static final Pattern NUMBER = Pattern.compile(AMOUNT);
    private static final Pattern MONEY = Pattern.compile("(?iu)(?:[¥￥$]|CNY)\\s*(" + AMOUNT + ")(?![0-9]|[.,][0-9])");
    private static final Pattern LOGIN = Pattern.compile("(?i)登录|登入|sign\\s*in|log\\s*in");
    private final PageLoader pages;

    public PriceExtractor(PageLoader pages) {
        this.pages = pages;
    }

    public Result fetch(String url) {
        if (url == null || url.isBlank()) throw new ValidationException("请输入商品页面网址");
        try {
            return extract(pages.load(url));
        } catch (IOException | IllegalArgumentException e) {
            throw new ValidationException("无法读取公开商品页，请检查网址或手动录入价格");
        }
    }

    public static Result extract(Document page) {
        if (LOGIN.matcher(page.title()).find() || page.selectFirst("form input[type=password]") != null) {
            throw new ValidationException("页面需要登录，请手动录入价格");
        }
        for (var script : page.select("script[type=application/ld+json]")) {
            try {
                var root = JsonCodec.read(script.data(), JsonNode.class);
                for (var offers : root.findValues("offers")) {
                    var price = offerPrice(offers);
                    if (price != null) return new Result(price, "json-ld");
                }
            } catch (IllegalArgumentException ignored) {
                // A malformed block must not hide the next product or a usable meta tag.
            }
        }
        for (var meta : page.select("meta[property=product:price:amount], meta[property=og:price:amount]")) {
            var price = amount(meta.attr("content"));
            if (price != null) return new Result(price, "meta");
        }
        page.select("script, style, noscript, iframe, nav, [hidden], [aria-hidden=true]").remove();
        var match = MONEY.matcher(page.body().text());
        while (match.find()) {
            var price = amount(match.group(1));
            if (price != null) return new Result(price, "text");
        }
        throw new ValidationException("页面未显示可识别的价格，可能需要登录，请手动录入价格");
    }

    private static BigDecimal offerPrice(JsonNode offers) {
        if (offers.isObject()) return amount(offers.path("price").asText());
        if (offers.isArray()) {
            for (var offer : offers) {
                var price = amount(offer.path("price").asText());
                if (price != null) return price;
            }
        }
        return null;
    }

    private static BigDecimal amount(String raw) {
        String value = raw.strip();
        if (!NUMBER.matcher(value).matches()) return null;
        var price = new BigDecimal(value.replace(",", ""));
        return price.precision() <= 18 ? price : null;
    }
}
