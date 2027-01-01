package io.a1ex.agent;

import io.a1ex.common.event.AgentStreamEvent.Insight;
import io.a1ex.common.model.*;
import io.a1ex.memory.*;
import java.util.*;
import java.util.stream.Collectors;

public final class MemoryAndPortraitHook implements MemoryContextHook, PostTurnMemoryHook {
    private final MemoryService memories;
    private final PortraitExtractor extractor;

    public MemoryAndPortraitHook(MemoryService memories, UserProfileService profile) {
        this.memories = memories;
        this.extractor = new PortraitExtractor(memories, profile);
    }

    @Override public String recall(Conversation c, String query) {
        // The context manager reads the current global and workspace Markdown files once per assembly.
        return memories.recall(query, 6).stream().map(m -> "[" + m.layer() + "] " + m.content())
                .collect(Collectors.joining("\n"));
    }

    @Override public List<Insight> extract(Conversation c, ChatMessage user, ChatMessage assistant) {
        return extractor.extract(c.id(), user.content());
    }
}
