package io.a1ex.llm;

import io.a1ex.common.model.ProviderType;
import java.math.BigDecimal;
import java.util.Map;

import static io.a1ex.common.model.ProviderType.*;

/** Standard uncached USD per million text tokens. Legacy model IDs retain historical list prices. */
public final class ModelPricing {
    private ModelPricing() {}

    private record Rate(BigDecimal input, BigDecimal output) {
        Rate(String input, String output) {
            this(new BigDecimal(input), new BigDecimal(output));
        }
    }

    // DeepSeek V3.2 (both modes), Moonshot international and OpenAI standard text rates.
    private static final Rate V3_2 = new Rate("0.28", "0.42");
    private static final Map<ProviderType, Map<String, Rate>> RATES = Map.of(
            DEEPSEEK, Map.of("deepseek-chat", V3_2, "deepseek-reasoner", V3_2),
            KIMI, Map.of("kimi-k2-0905-preview", new Rate("0.60", "2.50"),
                         "moonshot-v1-128k", new Rate("2.00", "5.00")),
            OPENAI, Map.of("gpt-4.1", new Rate("2.00", "8.00"),
                           "gpt-4o", new Rate("2.50", "10.00"),
                           "o3-mini", new Rate("1.10", "4.40")));

    public static BigDecimal estimate(ProviderType provider, String model, long input, long output) {
        if (input < 0 || output < 0) throw new IllegalArgumentException("Negative token count");
        var rate = RATES.getOrDefault(provider, Map.of()).get(model);
        if (rate == null) return BigDecimal.ZERO;
        return rate.input.multiply(BigDecimal.valueOf(input))
                .add(rate.output.multiply(BigDecimal.valueOf(output))).movePointLeft(6);
    }
}
