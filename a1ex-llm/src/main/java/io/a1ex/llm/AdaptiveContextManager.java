package io.a1ex.llm;

import dev.langchain4j.data.message.*;
import io.a1ex.common.error.*;
import io.a1ex.common.model.ChatMessage;
import io.a1ex.common.model.*;
import io.a1ex.common.util.TokenEstimator;
import io.a1ex.storage.DataDirectoryLayout;
import io.a1ex.storage.repo.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.stream.Collectors;

public final class AdaptiveContextManager {
    private final ConversationRepository chats;
    private final MessageRepository messages;
    private final ProviderRepository providers;
    private final PersonaRepository personas;
    private final WorkspaceRepository workspaces;
    private final ModelProfileRegistry profiles;
    private final LlmClient client;
    private final DataDirectoryLayout paths;

    public AdaptiveContextManager(ConversationRepository chats, MessageRepository messages,
                                  ProviderRepository providers, PersonaRepository personas,
                                  WorkspaceRepository workspaces, ModelProfileRegistry profiles,
                                  LlmClient client, DataDirectoryLayout paths) {
        this.chats = chats;
        this.messages = messages;
        this.providers = providers;
        this.personas = personas;
        this.workspaces = workspaces;
        this.profiles = profiles;
        this.client = client;
        this.paths = paths;
    }

    public record Context(ProviderConfig provider, ModelProfile profile,
                          List<dev.langchain4j.data.message.ChatMessage> prompt, int estimatedTokens) {}
    public record Compaction(boolean compacted, int beforeTokens, int afterTokens, int compactedMessages, String summaryText) {
        @com.fasterxml.jackson.annotation.JsonProperty
        public int savedTokens() { return Math.max(0, beforeTokens - afterTokens); }
    }

    public Conversation conversation(String id) {
        return chats.find(id).orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
    }

    private List<ChatMessage> active(Conversation c) {
        var history = messages.forConversation(c.id());
        if (c.summaryUpToMsgId() != null) {
            for (int i = 0; i < history.size(); i++) {
                if (history.get(i).id().equals(c.summaryUpToMsgId())) return history.subList(i + 1, history.size());
            }
        }
        return history;
    }

    private static String markdown(Path dir, String name) {
        Path path = dir.resolve(name);
        try {
            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && path.toRealPath().equals(path)
                    && Files.size(path) <= 65536) return Files.readString(path);
        } catch (IOException ignored) {
            // A missing or unreadable override leaves the built-in persona intact.
        }
        return "";
    }

    private String identity(Conversation c) {
        var persona = Optional.ofNullable(c.personaId()).flatMap(personas::find).or(personas::findDefault);
        var parts = new ArrayList<String>();
        persona.ifPresent(p -> {
            parts.add(p.soulMarkdown());
            parts.add(p.agentMarkdown());
        });
        parts.add(markdown(paths.identity(), "SOUL.md"));
        parts.add(markdown(paths.identity(), "AGENT.md"));
        parts.add(markdown(paths.identity(), "USER.md"));
        Optional.ofNullable(c.workspaceId()).flatMap(workspaces::find).ifPresent(w -> {
            Path root = Path.of(w.rootPath());
            parts.add("Workspace: " + w.name() + " " + Objects.toString(w.description(), ""));
            parts.add(markdown(root, "AGENT.md"));
            try {
                if (!root.toRealPath().equals(root)) return;
                try (var files = Files.list(root)) {
                    parts.add(files.limit(40).map(p -> p.getFileName().toString()).sorted().collect(Collectors.joining(", ")));
                }
            } catch (IOException ignored) {
                parts.add("Workspace unavailable");
            }
        });
        return parts.stream().filter(s -> !s.isBlank()).collect(Collectors.joining("\n"));
    }

    public boolean supports(ProviderConfig provider, String model, ReasoningEffort effort) {
        return profiles.resolve(provider, model).supportedReasoningEfforts().contains(effort);
    }

    public Context assemble(Conversation c, String memory, String rag) {
        var p = (c.providerId() == null ? providers.findDefault() : providers.find(c.providerId()))
                .orElseThrow(() -> new ValidationException("No provider configured"));
        var profile = profiles.resolve(p, c.modelId());
        return render(p, profile, identity(c) + "\n" + memory + "\n" + rag, c.summaryText(), active(c));
    }

    // Persisted answers are flattened across model steps. Never invent a tool_call_id or
    // replay concatenated private reasoning as though it belonged to a single assistant step.
    private static String historyText(ChatMessage message) {
        if (message.toolCalls().isEmpty()) return message.content();
        String tools = message.toolCalls().stream()
                .map(call -> call.toolName() + (call.success() ? " (ok)" : " (failed)"))
                .collect(Collectors.joining(", "));
        return "[Previous tools: " + trim(tools, 512) + "]\n" + message.content();
    }

    private Context render(ProviderConfig p, ModelProfile profile, String layers, String summary, List<ChatMessage> rows) {
        String system = layers + (summary == null ? "" : "\nEarlier conversation:\n" + summary);
        int budget = profile.contextWindow() - profile.maxOutputTokens();
        system = fit(system, Math.max(1, budget / 2));
        int tokens = 4 + TokenEstimator.estimate(system);
        var prompt = new ArrayList<dev.langchain4j.data.message.ChatMessage>();
        for (var m : rows.reversed()) {
            String content = m.role() == MessageRole.TOOL ? trim(m.content(), profile.maxToolResultChars()) : historyText(m);
            if (content.isBlank()) continue;
            if (m.role() == MessageRole.TOOL) content = "Tool result: " + content;
            if (m.role() == MessageRole.SYSTEM) content = "Context: " + content;
            int available = budget - tokens - 4;
            if (available <= 0) break;
            String fitted = fit(content, available);
            if (fitted.isBlank()) break;
            prompt.addFirst(switch (m.role()) {
                case ASSISTANT -> profile.supportsReasoning()
                        && (p.providerType() == ProviderType.DEEPSEEK || p.providerType() == ProviderType.KIMI)
                        ? UserMessage.from("[Quoted earlier assistant response]\n" + fitted)
                        : AiMessage.from(fitted);
                case USER, TOOL, SYSTEM -> UserMessage.from(fitted);
            });
            tokens += 4 + TokenEstimator.estimate(fitted);
            if (fitted.length() < content.length()) break;
        }
        if (!system.isBlank()) prompt.addFirst(SystemMessage.from(system));
        return new Context(p, profile, prompt, tokens);
    }

    public Compaction compact(String id, boolean force) {
        return compact(id, force, "", "");
    }

    public Compaction compact(String id, boolean force, String memory, String rag) {
        var c = conversation(id);
        var before = assemble(c, memory, rag);
        var rows = active(c);
        int count = rows.size() / 2;
        int tokens = before.estimatedTokens();
        if (count == 0 || (!force && tokens <= before.profile().softThreshold())) {
            return new Compaction(false, tokens, tokens, 0, Objects.toString(c.summaryText(), ""));
        }
        var old = rows.subList(0, count);
        String input = Objects.toString(c.summaryText(), "") + "\n" + old.stream()
                .map(m -> m.role() + ": " + trim(historyText(m), 1500)).collect(Collectors.joining("\n"));
        input = fit(input, Math.max(1, before.profile().softThreshold() - 48));
        String summary;
        try {
            summary = client.complete(new LlmClient.Request(before.provider(), before.profile(), List.of(
                    SystemMessage.from("Summarize facts, decisions and unresolved tasks briefly in the user's language."),
                    UserMessage.from(input)), List.of()));
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException error) {
            summary = null;
        }
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (summary == null || summary.isBlank()) summary = input.strip();
        summary = fit(summary, Math.max(1, Math.min(1024, tokens / 5)));
        var after = render(before.provider(), before.profile(), identity(c) + "\n" + memory + "\n" + rag,
                summary, rows.subList(count, rows.size()));
        if (!chats.advanceSummary(c, summary, old.getLast().id(), after.estimatedTokens())) {
            throw new A1exException(ErrorCode.CONFLICT, "Conversation changed during compaction");
        }
        return new Compaction(true, tokens, after.estimatedTokens(), count, summary);
    }

    public static String trim(String s, int limit) {
        if (s.length() <= limit) return s;
        if (limit <= 3) return s.substring(0, Math.max(0, limit));
        int left = (limit - 3) / 2;
        int right = s.length() - (limit - 3 - left);
        if (left > 0 && Character.isHighSurrogate(s.charAt(left - 1))) left--;
        if (Character.isLowSurrogate(s.charAt(right))) right++;
        return s.substring(0, left) + "..." + s.substring(right);
    }

    private static String fit(String s, int tokens) {
        int size = TokenEstimator.estimate(s);
        while (size > tokens && !s.isEmpty()) {
            s = trim(s, (int) ((long) s.length() * tokens / size));
            size = TokenEstimator.estimate(s);
        }
        return s;
    }
}
