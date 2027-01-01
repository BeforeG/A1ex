package io.a1ex.agent;

import io.a1ex.common.event.AgentStreamEvent.Insight;
import io.a1ex.common.model.*;
import java.util.List;

@FunctionalInterface
public interface PostTurnMemoryHook {
    List<Insight> extract(Conversation conversation, ChatMessage user, ChatMessage assistant);
    PostTurnMemoryHook NONE = (c, u, a) -> List.of();
}
