package io.a1ex.tools;

import io.a1ex.common.error.SecurityViolationException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class WebFetchSsrfTest {
    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1", "http://127.1", "http://2130706433", "http://10.2.3.4",
            "http://169.254.169.254", "http://172.19.3.1", "http://192.168.1.3", "http://0.0.0.0",
            "http://224.0.0.1", "http://[::1]", "http://[fc00::1]", "http://[fe80::1]",
            "http://[::ffff:127.0.0.1]", "file:///tmp/secret", "http://user@127.0.0.1"})
    void blocksBeforeAnyConnection(String uri) {
        assertThatThrownBy(() -> WebFetch.fetch(uri)).isInstanceOf(SecurityViolationException.class);
    }
}
