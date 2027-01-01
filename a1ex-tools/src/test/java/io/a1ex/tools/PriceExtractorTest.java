package io.a1ex.tools;

import io.a1ex.common.error.*;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.*;

class PriceExtractorTest {
    @Test void structuredOffersWinOverMetaAndText() {
        var result = PriceExtractor.extract(Jsoup.parse("""
                <script type="application/ld+json">bad</script>
                <script type="application/ld+json">
                {"@graph":[{"offers":[{"price":null},{"price":199.95}]}]}
                </script>
                <meta property="product:price:amount" content="200">¥300
                """));
        assertThat(result.price()).isEqualByComparingTo("199.95");
        assertThat(result.extractedFrom()).isEqualTo("json-ld");
    }

    @Test void ignoresInvalidOffersAndHiddenText() {
        for (String key : new String[]{"product:price:amount", "og:price:amount"}) {
            var result = PriceExtractor.extract(Jsoup.parse("""
                    <script type="application/ld+json">{"offers":{"price":"-1"}}</script>
                    <meta content="1,289" property="%s">¥300
                    """.formatted(key)));
            assertThat(result.price()).isEqualByComparingTo("1289");
            assertThat(result.extractedFrom()).isEqualTo("meta");
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"¥1299.00|1299", "￥2,499|2499", "CNY 999|999", "$199.99|199.99"})
    void currencyText(String input, String value) {
        var result = PriceExtractor.extract(Jsoup.parse("<p hidden>¥1</p><p>" + input + "</p>"));
        assertThat(result.price()).isEqualByComparingTo(value);
        assertThat(result.extractedFrom()).isEqualTo("text");
    }

    @Test void noGuessOnLoginOrInvalidPrice() {
        for (String html : new String[]{"<title>登录</title>¥1", "请咨询", "￥2,49", "¥-20", "<script>¥1</script>"}) {
            assertThatThrownBy(() -> PriceExtractor.extract(Jsoup.parse(html)))
                    .isInstanceOf(ValidationException.class).hasMessageContaining("手动录入");
        }
    }

    @Test void onlyPublicPagesAreAllowed() {
        var prices = new PriceExtractor(WebFetch::document);
        for (String url : new String[]{"http://127.0.0.1/", "https://192.168.1.1", "http://[::1]", "file:///tmp/a"}) {
            assertThatThrownBy(() -> prices.fetch(url)).isInstanceOf(SecurityViolationException.class);
        }
    }
}
