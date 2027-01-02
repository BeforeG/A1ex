package io.a1ex.llm;

import io.a1ex.common.error.ValidationException;
import io.a1ex.common.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.*;

class ReasoningOptionsTest {
    private LlmClient.Request request(ProviderType type, String id, ReasoningEffort effort) {
        var p = new ProviderConfig("test", "test", type, AuthMode.API_KEY, "https://test.invalid", id,
                Map.of(), null, true, false);
        var profile = new ModelProfileRegistry().resolve(p, null);
        return new LlmClient.Request(p, profile, List.of(), List.of(), effort);
    }

    @ParameterizedTest
    @CsvSource({
        "DEEPSEEK,deepseek-flash,OFF,disabled,,false",
        "DEEPSEEK,deepseek-v4-pro,LOW,enabled,low,true",
        "DEEPSEEK,deepseek-v4-flash,HIGH,enabled,high,true",
        "OPENAI,o3-mini,MEDIUM,,medium,false",
        "OPENAI,gpt-5.1,OFF,,none,false",
        "OLLAMA,qwen3:8b,OFF,,none,false",
        "OLLAMA,gpt-oss:20b,LOW,,low,false",
        "KIMI,kimi-k2.5,OFF,disabled,,false",
        "KIMI,kimi-k2.5,HIGH,enabled,,true",
        "KIMI,kimi-k3.1-pro,LOW,,low,true"
    })
    void wireControls(ProviderType type, String id, ReasoningEffort effort, String toggle, String level, boolean replay) {
        var options = ReasoningOptions.forRequest(request(type, id, effort));
        assertThat(options.replay()).isEqualTo(replay);
        assertThat(options.parameters().get("thinking")).isEqualTo(toggle == null ? null : Map.of("type", toggle));
        assertThat(options.parameters().get("reasoning_effort")).isEqualTo(level);
    }

    @ParameterizedTest
    @CsvSource({"DEEPSEEK,deepseek-chat", "DEEPSEEK,deepseek-reasoner", "OPENAI,gpt-4.1",
            "KIMI,kimi-k2-0905-preview", "OLLAMA,deepseek-r1:8b", "CUSTOM,o3-mini"})
    void fixedModelsAreNotGivenInventedControls(ProviderType type, String id) {
        var request = request(type, id, null);
        assertThat(request.profile().supportedReasoningEfforts()).isEmpty();
        var options = ReasoningOptions.forRequest(request);
        assertThat(options.parameters()).isEmpty();
        assertThat(options.replay()).isEqualTo(id.equals("deepseek-reasoner"));
        assertThatThrownBy(() -> ReasoningOptions.forRequest(request(type, id, ReasoningEffort.OFF)))
                .isInstanceOf(ValidationException.class);
    }

    @Test void timeoutsDoNotExposeCauses() {
        var failure = ModelFailure.classify(new java.net.http.HttpTimeoutException("private"));
        assertThat(failure.getMessage()).contains("超时").doesNotContain("private");
        assertThat(failure.httpStatus()).isNull();
        assertThat(failure.retryable()).isTrue();
    }
}
