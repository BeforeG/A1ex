package io.a1ex.llm;

import io.a1ex.common.model.ProviderType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.*;

class ModelPricingTest {
    @ParameterizedTest
    @CsvSource({
        "DEEPSEEK,deepseek-chat,0.28,0.42", "DEEPSEEK,deepseek-reasoner,0.28,0.42",
        "KIMI,kimi-k2-0905-preview,0.6,2.5", "KIMI,moonshot-v1-128k,2,5",
        "OPENAI,gpt-4.1,2,8", "OPENAI,gpt-4o,2.5,10", "OPENAI,o3-mini,1.1,4.4",
        "OLLAMA,gpt-4o,0,0", "CUSTOM,gpt-4o,0,0", "OPENAI,unknown,0,0"
    })
    void pricesEachDirection(ProviderType provider, String model, String input, String output) {
        assertThat(ModelPricing.estimate(provider, model, 1_000_000, 0)).isEqualByComparingTo(input);
        assertThat(ModelPricing.estimate(provider, model, 0, 1_000_000)).isEqualByComparingTo(output);
    }

    @Test void preservesFractionalCents() {
        assertThat(ModelPricing.estimate(ProviderType.DEEPSEEK, "deepseek-chat", 1, 2))
                .isEqualByComparingTo("0.00000112");
        assertThatThrownBy(() -> ModelPricing.estimate(ProviderType.KIMI, "k2", -1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
