package io.a1ex.common.util;

import com.fasterxml.jackson.core.type.TypeReference;
import io.a1ex.common.event.AgentStreamEvent;
import io.a1ex.common.model.RagCitation;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

class JsonCodecTest {
    record Example(Instant time) {}

    @Test
    void acceptsFutureFieldsAndPreservesIsoTime() {
        List<Example> examples = JsonCodec.read("[{\"time\":\"2026-01-01T00:00:00Z\",\"extra\":42}]",
                new TypeReference<>() {});
        assertThat(JsonCodec.write(examples)).isEqualTo("[{\"time\":\"2026-01-01T00:00:00Z\"}]");
        assertThatThrownBy(() -> JsonCodec.read("{", Example.class)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void legacyCitationsHaveNoInventedPageOrHeading() {
        var citation = JsonCodec.read("""
                {"docId":"doc","docName":"notes","chunkIndex":3,"score":0.5,"snippet":"text"}
                """, RagCitation.class);
        assertThat(citation.page()).isNull();
        assertThat(citation.section()).isNull();
        assertThat(citation.chunkIndex()).isEqualTo(3);
    }

    @Test
    void streamEventHasSeparateNameAndPayload() {
        var event = new AgentStreamEvent.Token("run", "好");
        assertThat(event.eventName()).isEqualTo("token");
        assertThat(JsonCodec.write(event)).isEqualTo("{\"runId\":\"run\",\"delta\":\"好\"}");
        assertThat(AgentStreamEvent.class.getPermittedSubclasses()).hasSize(12);
    }

    @Test
    void idsAreUniqueAndUrlSafe() {
        var ids = IntStream.range(0, 1000).parallel().mapToObj(i -> Ids.next()).toList();
        assertThat(ids).doesNotHaveDuplicates().allMatch(id -> id.matches("[A-Za-z0-9_-]{22}"));
    }
}
