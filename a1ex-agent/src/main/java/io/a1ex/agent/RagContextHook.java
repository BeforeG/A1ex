package io.a1ex.agent;

import io.a1ex.common.model.*;
import java.util.List;

@FunctionalInterface
public interface RagContextHook {
    record Retrieval(String context, List<RagCitation> citations) {}
    Retrieval retrieve(Conversation conversation, String query, List<String> attachmentIds);
    RagContextHook NONE = (c, q, ids) -> new Retrieval("", List.of());
}
