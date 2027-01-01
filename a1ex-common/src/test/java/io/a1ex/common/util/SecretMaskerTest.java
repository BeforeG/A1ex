package io.a1ex.common.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class SecretMaskerTest {
    @Test
    void onlyShowsSuffixForLongKeys() {
        assertThat(SecretMasker.mask("sk-abcdefgh1234")).isEqualTo("sk-****1234");
        assertThat(SecretMasker.mask("short")).isEqualTo("****");
        assertThat(SecretMasker.mask(null)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Authorization: Bearer private-value", "Bearer private-value",
            "password='a private-value'", "{\"apiKey\":\"private-value\"}", "sk-private-value",
            "smtp_password=private-value", "X-API-Key: private-value", "access_token=private-value&n=1"})
    void redactsCredentials(String input) {
        assertThat(SecretMasker.redact(input)).contains("****").doesNotContain("private-value");
    }
}
