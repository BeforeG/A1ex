package io.a1ex.memory;

import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.*;
import io.a1ex.storage.repo.MemoryRepository;
import java.time.Instant;
import java.util.*;

public final class MemoryService {
    public record Input(MemoryLayer layer, String content, Integer importance, List<String> tags, Boolean pinned) {}
    private final MemoryRepository repo;

    public MemoryService(MemoryRepository repo) { this.repo = repo; }

    public List<MemoryItem> list(MemoryLayer layer, String q) { return repo.search(layer, q); }

    public MemoryItem save(String id, Input input) {
        return store(id, input, null);
    }

    public synchronized Optional<MemoryItem> learn(String source, Input input) {
        if (repo.contains(input.layer(), input.content())) {
            return Optional.empty();
        }
        return Optional.of(store(null, input, source));
    }

    private MemoryItem store(String id, Input input, String source) {
        var old = id == null ? new MemoryItem(Ids.next(), input.layer(), "", 3, source == null ? 1 : .8,
                List.of(), false, source, null, 0, null, Instant.now()) :
                repo.find(id).orElseThrow(() -> new ResourceNotFoundException("Memory not found"));
        String content = Objects.requireNonNullElse(input.content(), old.content()).strip();
        int weight = input.importance() == null ? old.importance() : input.importance();
        var layer = input.layer() == null ? old.layer() : input.layer();
        if (layer == null || content.isBlank() || content.length() > 8000 || weight < 1 || weight > 5) {
            throw new ValidationException("Invalid memory layer, content or importance");
        }
        var item = new MemoryItem(old.id(), layer, content, weight, old.confidence(),
                Objects.requireNonNullElse(input.tags(), old.tags()), input.pinned() == null ? old.pinned() : input.pinned(),
                old.sourceConversationId(), LexicalVectors.embed(content), old.accessCount(), old.lastAccessedAt(), old.createdAt());
        repo.save(item);
        return item;
    }

    public void delete(String id) {
        if (!repo.delete(id)) throw new ResourceNotFoundException("Memory not found");
    }

    public List<MemoryItem> recall(String query, int topK) {
        var vector = LexicalVectors.embed(query);
        record Scored(MemoryItem item, double score) {}
        var selected = repo.list().stream().map(m -> {
            double similarity = LexicalVectors.dot(vector, m.embedding());
            if (!query.isBlank() && m.content().toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))) similarity += .5;
            return new Scored(m, (m.pinned() ? 10 : 0) + similarity + .04 * m.importance());
        }).sorted(Comparator.comparingDouble(Scored::score).reversed()).toList();
        var result = new ArrayList<MemoryItem>();
        int regular = 0;
        for (var entry : selected) {
            var m = entry.item();
            if (!m.pinned() && (entry.score() < .15 || regular++ >= topK)) continue;
            if (repo.recordAccess(m.id(), Instant.now())) repo.find(m.id()).ifPresent(result::add);
        }
        return result;
    }
}
