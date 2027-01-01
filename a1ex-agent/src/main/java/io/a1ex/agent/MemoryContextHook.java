package io.a1ex.agent;

import io.a1ex.common.model.Conversation;

@FunctionalInterface
public interface MemoryContextHook {
    String recall(Conversation conversation, String query);
    MemoryContextHook NONE = (c, q) -> "";
}
