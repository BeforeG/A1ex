package io.a1ex.rag;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BgeLocalEmbeddingProviderTest {
    @Test void healthIsLazyAndLoadFailureIsSticky() {
        var loads = new AtomicInteger();
        var provider = new BgeLocalEmbeddingProvider(() -> {
            loads.incrementAndGet();
            throw new UnsatisfiedLinkError();
        });
        assertThat(provider.engineName()).isEqualTo("bge-small-zh-v1.5-q");
        assertThat(loads.get()).isZero();
        var fallback = new HashedLexicalVectorProvider();
        for (var input : new String[]{"索引", "检索"}) {
            assertThat(provider.embed(input)).containsExactly(fallback.embed(input));
        }
        assertThat(provider.engineName()).isEqualTo("hashed");
        assertThat(loads.get()).isOne();
    }

    @Test void switchesAfterRuntimeFailure() {
        var provider = new BgeLocalEmbeddingProvider(() -> input -> {
            if (input.equals("ok")) return new float[]{1};
            throw new IllegalStateException();
        });
        assertThat(provider.embed("ok")).containsExactly(1f);
        assertThat(provider.engineName()).isEqualTo("bge-small-zh-v1.5-q");
        assertThat(provider.embed("error")).containsExactly(new HashedLexicalVectorProvider().embed("error"));
        assertThat(provider.engineName()).isEqualTo("hashed");
    }
}
