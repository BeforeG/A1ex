package io.github.beforeg.a1ex.app.memory;

import io.github.beforeg.a1ex.infra.memory.MemoryEntry;
import io.github.beforeg.a1ex.infra.memory.MemoryProfileBuilder;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * 每次回答前生成「用户画像」提示：只读已确认的记忆，按当前问题挑相关的，长度有限。
 *
 * <p>总开关关掉或没有已确认记忆时返回空；删除一条已确认记忆后，下一次回答的画像里自然就没有它了。
 */
@Service
public class MemoryProfileService {

    private final MemoryRepository memories;
    private final MemorySettings memorySettings;

    public MemoryProfileService(MemoryRepository memories, MemorySettings memorySettings) {
        this.memories = memories;
        this.memorySettings = memorySettings;
    }

    /**
     * 生成当前问题的画像提示。
     *
     * @param question 用户本轮问题
     * @return 要注入的系统提示；没有内容时为空
     */
    public Optional<String> blockFor(String question) {
        if (!memorySettings.isEnabled()) {
            return Optional.empty();
        }
        List<MemoryEntry> confirmed = memories.listConfirmed();
        if (confirmed.isEmpty()) {
            return Optional.empty();
        }
        MemoryProfileBuilder.Profile profile = MemoryProfileBuilder.build(question, confirmed);
        return profile.isEmpty() ? Optional.empty() : Optional.of(profile.text());
    }
}
