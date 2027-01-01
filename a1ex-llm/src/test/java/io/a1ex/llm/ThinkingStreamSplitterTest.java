package io.a1ex.llm;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ThinkingStreamSplitterTest {
    @Test void allChunkBoundariesAreEquivalent() {
        String original = "a < b<think>你好</think>done<think>x</think>!";
        for (int i = 0; i <= original.length(); i++) {
            var text = new StringBuilder();
            var thought = new StringBuilder();
            var splitter = new ThinkingStreamSplitter(text::append, thought::append);
            splitter.accept(original.substring(0, i));
            splitter.accept(original.substring(i));
            splitter.finish();
            assertThat(text.toString()).isEqualTo("a < bdone!");
            assertThat(thought.toString()).isEqualTo("你好x");
        }
    }

    @Test void unfinishedReasoningDoesNotLeak() {
        var text = new StringBuilder();
        var thought = new StringBuilder();
        var splitter = new ThinkingStreamSplitter(text::append, thought::append);
        "hello<think>secret</thi".chars().forEach(c -> splitter.accept(String.valueOf((char) c)));
        splitter.finish();
        assertThat(text.toString()).isEqualTo("hello");
        assertThat(thought.toString()).isEqualTo("secret");
    }
}
