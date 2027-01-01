package io.a1ex.common.util;

import io.a1ex.common.model.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class TokenEstimatorTest {
    @Test
    void estimatesMixedTextAndSupplementaryCharacters() {
        assertThat(TokenEstimator.estimate(null)).isZero();
        assertThat(TokenEstimator.estimate("")).isZero();
        assertThat(TokenEstimator.estimate("hello world")).isEqualTo(3);
        assertThat(TokenEstimator.estimate("中文测试")).isEqualTo(4);
        assertThat(TokenEstimator.estimate("接口test🙂")).isEqualTo(5);
        assertThat(TokenEstimator.estimate("x+=y();")).isGreaterThan(TokenEstimator.estimate("example"));
    }

    @Test
    void includesMessageFramingAndStructuredContext() {
        var plain = new ChatMessage("1", "c", MessageRole.USER, "你好", null, null, null, 0, 0, null);
        var cited = new ChatMessage("2", "c", MessageRole.ASSISTANT, "你好", "分析", null,
                List.of(new RagCitation("doc", "file", 1, .5, "出处")), 0, 0, null);
        assertThat(TokenEstimator.estimateMessages()).isZero();
        assertThat(TokenEstimator.estimateMessages(plain)).isEqualTo(9);
        assertThat(TokenEstimator.estimateMessages(List.of(plain, cited))).isGreaterThan(15);
    }
}
