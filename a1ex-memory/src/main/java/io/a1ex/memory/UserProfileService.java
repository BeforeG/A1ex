package io.a1ex.memory;

import io.a1ex.common.error.*;
import io.a1ex.common.model.*;
import io.a1ex.common.util.Ids;
import io.a1ex.storage.repo.*;
import java.time.Instant;
import java.util.*;

public final class UserProfileService {
    public record Input(TraitCategory category, String traitKey, String traitValue, Boolean userVerified) {}
    public record Metrics(int totalMemories, int verifiedTraits, int totalConversations) {}
    public record Profile(List<UserProfileTrait> traits, Map<TraitCategory, List<UserProfileTrait>> grouped,
                          String summaryMarkdown, Metrics metrics) {}
    private final UserProfileRepository repo;
    private final MemoryRepository memories;
    private final ConversationRepository chats;
    private final IdentityFileManager files;
    private static final Map<TraitCategory, String> LABELS = Map.of(TraitCategory.IDENTITY, "身份",
            TraitCategory.HABIT, "日常习惯", TraitCategory.INTEREST, "兴趣", TraitCategory.WORK_STYLE, "协作方式",
            TraitCategory.GOAL, "近期目标", TraitCategory.PREFERENCE, "偏好");

    public UserProfileService(UserProfileRepository repo, MemoryRepository memories, ConversationRepository chats,
                              IdentityFileManager files) {
        this.repo = repo;
        this.memories = memories;
        this.chats = chats;
        this.files = files;
    }

    public UserProfileTrait save(String id, Input input) {
        var old = id == null ? new UserProfileTrait(Ids.next(), input.category(), "", "", 1, 1, true, Instant.now())
                : repo.find(id).orElseThrow(() -> new ResourceNotFoundException("Trait not found"));
        var t = new UserProfileTrait(old.id(), input.category() == null ? old.category() : input.category(),
                Objects.requireNonNullElse(input.traitKey(), old.traitKey()).strip(),
                Objects.requireNonNullElse(input.traitValue(), old.traitValue()).strip(), old.confidence(),
                old.evidenceCount(), input.userVerified() == null ? old.userVerified() : input.userVerified(), Instant.now());
        if (t.category() == null || t.traitKey().isBlank() || t.traitValue().isBlank()) throw new ValidationException("Invalid trait");
        repo.save(t);
        return t;
    }

    public synchronized void observe(TraitCategory category, String key, String value) {
        var old = repo.byCategory(category).stream().filter(t -> t.traitKey().equals(key)).findFirst();
        if (old.isPresent() && old.get().userVerified()) return;
        int count = old.filter(t -> t.traitValue().equals(value)).map(UserProfileTrait::evidenceCount).orElse(0) + 1;
        repo.save(new UserProfileTrait(old.map(UserProfileTrait::id).orElseGet(Ids::next), category, key, value,
                Math.min(.95, .65 + .05 * count), count, false, Instant.now()));
    }

    public void delete(String id) {
        if (!repo.delete(id)) throw new ResourceNotFoundException("Trait not found");
    }

    public Profile getProfile() {
        var traits = repo.list();
        var grouped = new EnumMap<TraitCategory, List<UserProfileTrait>>(TraitCategory.class);
        var summary = new StringBuilder("# 我的协作档案\n");
        for (var category : TraitCategory.values()) {
            var entries = traits.stream().filter(t -> t.category() == category).toList();
            grouped.put(category, entries);
            var verified = entries.stream().filter(UserProfileTrait::userVerified).toList();
            if (!verified.isEmpty()) {
                summary.append("\n## ").append(LABELS.get(category)).append("\n");
                verified.forEach(t -> summary.append("- ").append(t.traitKey()).append("：").append(t.traitValue()).append("\n"));
            }
        }
        var all = memories.search(null, "");
        summary.append("\n## 重要记忆\n");
        all.stream().filter(m -> m.pinned() || m.importance() >= 4).limit(12)
                .forEach(m -> summary.append("- ").append(m.content()).append("\n"));
        var metrics = new Metrics(all.size(), (int) traits.stream().filter(UserProfileTrait::userVerified).count(), chats.list().size());
        return new Profile(traits, grouped, summary.toString(), metrics);
    }

    public Profile refreshProfile() {
        var profile = getProfile();
        files.save("user", profile.summaryMarkdown(), null);
        return profile;
    }
}
