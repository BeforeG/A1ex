package io.a1ex.server.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import io.a1ex.agent.AgentHarnessService;
import io.a1ex.agent.NotificationBus;
import io.a1ex.common.event.AgentStreamEvent.ApprovalRequired;
import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.Ids;
import io.a1ex.llm.AdaptiveContextManager;
import io.a1ex.storage.repo.*;
import io.a1ex.tools.ToolPolicyEngine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;

@RestController
@RequestMapping("/api/v1")
public class ConversationController {
    private final ConversationRepository chats;
    private final MessageRepository messages;
    private final ProviderRepository providers;
    private final PersonaRepository personas;
    private final WorkspaceRepository workspaces;
    private final AdaptiveContextManager contexts;
    private final AgentHarnessService agent;
    private final ToolPolicyEngine policy;
    private final NotificationBus notifications;

    public ConversationController(ConversationRepository chats, MessageRepository messages, ProviderRepository providers,
                                  PersonaRepository personas, WorkspaceRepository workspaces, AdaptiveContextManager contexts,
                                  AgentHarnessService agent, ToolPolicyEngine policy, NotificationBus notifications) {
        this.notifications = notifications;
        this.chats = chats;
        this.messages = messages;
        this.providers = providers;
        this.personas = personas;
        this.workspaces = workspaces;
        this.contexts = contexts;
        this.agent = agent;
        this.policy = policy;
    }

    public record Detail(@JsonUnwrapped Conversation conversation, List<ChatMessage> messages, int contextWindow,
                         int softThreshold) {}
    public record Input(@NotBlank String content, List<String> attachmentDocIds, boolean planMode,
                        Boolean enableTools, Boolean enableRag) {}

    @GetMapping("/conversations")
    Items<Conversation> list(@RequestParam(required = false) String workspaceId,
                             @RequestParam(defaultValue = "false") boolean archived) {
        return new Items<>(chats.list(workspaceId, archived));
    }

    @GetMapping("/conversations/{id}")
    Detail detail(@PathVariable String id) {
        var c = contexts.conversation(id);
        var profile = contexts.assemble(c, "", "").profile();
        return new Detail(c, messages.forConversation(id), profile.contextWindow(), profile.softThreshold());
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    Conversation create(@RequestBody JsonNode body) {
        return save(body, null);
    }

    @PatchMapping("/conversations/{id}")
    Conversation patch(@PathVariable String id, @RequestBody JsonNode body) {
        checkIdle(id);
        return save(body, contexts.conversation(id));
    }

    private static String field(JsonNode node, String key, String fallback) {
        if (!node.has(key)) return fallback;
        if (node.get(key).isNull()) return null;
        if (!node.get(key).isTextual() || node.get(key).asText().isBlank()) {
            throw new ValidationException("Invalid " + key);
        }
        return node.get(key).asText();
    }

    private Conversation save(JsonNode body, Conversation old) {
        if (!body.isObject()) throw new ValidationException("Expected conversation settings");
        String provider = field(body, "providerId", old == null ? null : old.providerId());
        var p = (provider == null ? providers.findDefault() : providers.find(provider))
                .orElseThrow(() -> new ValidationException("Unknown provider"));
        var now = Instant.now();
        String title = field(body, "title", old == null ? "新对话" : old.title());
        String workspace = field(body, "workspaceId", old == null ? null : old.workspaceId());
        if (title == null || workspace != null && workspaces.find(workspace).isEmpty()) {
            throw new ValidationException("Invalid title or workspace");
        }
        String persona = field(body, "personaId", old == null ? personas.findDefault().map(Persona::id).orElse(null) : old.personaId());
        if (persona != null && personas.find(persona).isEmpty()) throw new ValidationException("Unknown persona");
        String model = field(body, "modelId", old != null && p.id().equals(old.providerId()) ? old.modelId() : p.defaultModel());
        List<String> collections = old == null ? List.of() : old.ragCollectionIds();
        if (body.has("ragCollectionIds")) {
            if (!body.get("ragCollectionIds").isArray()) throw new ValidationException("Expected collection IDs");
            collections = new ArrayList<>();
            for (var item : body.get("ragCollectionIds")) {
                if (!item.isTextual()) throw new ValidationException("Expected collection ID");
                collections.add(item.asText());
            }
        }
        if (body.has("archived") && !body.get("archived").isBoolean()) throw new ValidationException("Invalid archived flag");
        var c = new Conversation(old == null ? Ids.next() : old.id(), title, workspace, p.id(),
                model == null ? p.defaultModel() : model, persona, collections, old == null ? null : old.summaryText(),
                old == null ? null : old.summaryUpToMsgId(), old == null ? 0 : old.estimatedTokens(),
                old == null ? 0 : old.compactedCount(), body.path("archived").asBoolean(old != null && old.archived()),
                old == null ? now : old.createdAt(), now);
        chats.save(c);
        if (old != null && !Objects.equals(workspace, old.workspaceId())) policy.forget(c.id());
        return c;
    }

    private void checkIdle(String id) {
        if (agent.busy(id)) throw new A1exException(ErrorCode.CONFLICT, "Conversation is running");
    }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String id) {
        checkIdle(id);
        if (!chats.delete(id)) throw new ResourceNotFoundException("Conversation not found");
        policy.forget(id);
    }

    @PostMapping("/conversations/{id}/compact")
    AdaptiveContextManager.Compaction compact(@PathVariable String id) {
        checkIdle(id);
        return contexts.compact(id, true);
    }

    @PostMapping(value = "/conversations/{id}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@PathVariable String id, @RequestBody @Valid Input input) {
        var emitter = new SseEmitter(600_000L);
        var turn = new AgentHarnessService.Turn(input.content(), input.attachmentDocIds(), input.planMode(),
                !Boolean.FALSE.equals(input.enableTools()), !Boolean.FALSE.equals(input.enableRag()));
        String run = agent.runTurn(id, turn, event -> {
            try {
                emitter.send(SseEmitter.event().name(event.eventName()).data(event, MediaType.APPLICATION_JSON));
                if (event instanceof ApprovalRequired approval) notifications.publish("approval", approval);
            } catch (IOException | IllegalStateException e) {
                agent.cancelRun(event.runId());
                throw new CancellationException();
            }
        }, emitter::complete);
        emitter.onTimeout(() -> agent.cancelRun(run));
        emitter.onError(error -> agent.cancelRun(run));
        emitter.onCompletion(() -> agent.cancelRun(run));
        return emitter;
    }

    @PostMapping("/runs/{runId}/cancel")
    Map<String, Boolean> cancel(@PathVariable String runId) {
        if (!agent.cancelRun(runId)) throw new ResourceNotFoundException("Run not found");
        return Map.of("cancelled", true);
    }
}
