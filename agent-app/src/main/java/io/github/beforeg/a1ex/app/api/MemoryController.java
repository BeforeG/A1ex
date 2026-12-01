package io.github.beforeg.a1ex.app.api;

import io.github.beforeg.a1ex.infra.memory.MemoryEntry;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import io.github.beforeg.a1ex.infra.memory.MemoryStatus;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 长期记忆管理：列表、确认、拒绝、删除、总开关。 */
@RestController
@RequestMapping("/api/memories")
public class MemoryController {

    private final MemoryRepository memories;
    private final MemorySettings memorySettings;

    public MemoryController(MemoryRepository memories, MemorySettings memorySettings) {
        this.memories = memories;
        this.memorySettings = memorySettings;
    }

    /** 全部记忆（新创建的在前）与开关状态。 */
    @GetMapping
    public MemoryView list() {
        return new MemoryView(
                memorySettings.isEnabled(),
                memories.list().stream().map(MemoryController::item).toList());
    }

    /** 总开关。 */
    @GetMapping("/settings")
    public Map<String, Object> settings() {
        return Map.of("enabled", memorySettings.isEnabled());
    }

    /** 打开或关闭长期记忆；关掉后不再提取也不注入画像，已有记忆保留。 */
    @PutMapping("/settings")
    public Map<String, Object> saveSettings(@RequestBody SettingsRequest request) {
        if (request == null || request.enabled() == null) {
            throw new IllegalArgumentException("缺少 enabled 字段");
        }
        memorySettings.setEnabled(request.enabled());
        return Map.of("enabled", memorySettings.isEnabled());
    }

    /** 确认一条待确认记忆，确认后才进入画像。 */
    @PostMapping("/{id}/confirm")
    public Map<String, Object> confirm(@PathVariable String id) {
        MemoryEntry entry = requirePending(id);
        memories.confirm(entry.id());
        return Map.of("updated", true, "status", MemoryStatus.CONFIRMED.code());
    }

    /** 拒绝一条待确认记忆。 */
    @PostMapping("/{id}/reject")
    public Map<String, Object> reject(@PathVariable String id) {
        MemoryEntry entry = requirePending(id);
        memories.reject(entry.id());
        return Map.of("updated", true, "status", MemoryStatus.REJECTED.code());
    }

    /** 删除一条记忆（任何状态都可以），删除后画像里不再出现。 */
    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable String id) {
        if (!memories.delete(id)) {
            throw new IllegalArgumentException("记忆不存在：" + id);
        }
        return Map.of("deleted", true);
    }

    /** 只有待确认的记忆能确认/拒绝，其余给 400 并说明原因。 */
    private MemoryEntry requirePending(String id) {
        MemoryEntry entry =
                memories.find(id).orElseThrow(() -> new IllegalArgumentException("记忆不存在：" + id));
        if (entry.status() != MemoryStatus.PENDING) {
            throw new IllegalArgumentException("只有待确认的记忆可以操作");
        }
        return entry;
    }

    private static MemoryItem item(MemoryEntry entry) {
        return new MemoryItem(
                entry.id(),
                entry.kind().code(),
                entry.content(),
                entry.status().code(),
                entry.createdAt().toString(),
                entry.confirmedAt() == null ? null : entry.confirmedAt().toString());
    }

    /**
     * 记忆列表与开关。
     *
     * @param enabled 总开关是否打开
     * @param memories 全部记忆
     */
    public record MemoryView(boolean enabled, List<MemoryItem> memories) {}

    /**
     * 一条记忆。
     *
     * @param id 记忆 id
     * @param kind 类型：preference / fact / profile
     * @param content 正文
     * @param status 状态：pending / confirmed / rejected
     * @param createdAt 创建时间
     * @param confirmedAt 确认时间；未确认时为 {@code null}
     */
    public record MemoryItem(
            String id,
            String kind,
            String content,
            String status,
            String createdAt,
            String confirmedAt) {}

    /** 开关请求。 */
    public record SettingsRequest(Boolean enabled) {}
}
