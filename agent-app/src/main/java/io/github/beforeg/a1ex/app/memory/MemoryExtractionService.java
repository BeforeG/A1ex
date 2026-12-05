package io.github.beforeg.a1ex.app.memory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import io.github.beforeg.a1ex.core.model.ModelProvider;
import io.github.beforeg.a1ex.core.model.ModelSettings;
import io.github.beforeg.a1ex.infra.db.UserContext;
import io.github.beforeg.a1ex.infra.memory.MemoryException;
import io.github.beforeg.a1ex.infra.memory.MemoryKind;
import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import io.github.beforeg.a1ex.infra.memory.MemoryStatus;
import io.github.beforeg.a1ex.infra.memory.SensitiveContentFilter;
import io.github.beforeg.a1ex.infra.settings.MemorySettings;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 从一轮对话里提取值得长期记住的内容，存成「待确认」记忆。
 *
 * <p>回答结束后异步跑，不拖慢对话；任何失败（没 Key、模型返回乱码、网络错误）都只记日志。 提炼出来的记忆必须过三道关：类型合法、长度合适、不含敏感信息，并且不能和已有记忆重复。
 * 真正生效要等用户在记忆管理页确认（见 M5-2/M5-3）。
 */
@Service
public class MemoryExtractionService {

    private static final Logger log = LoggerFactory.getLogger(MemoryExtractionService.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 一轮对话最多提取几条。 */
    static final int MAX_CANDIDATES = 3;

    /** 待确认记忆超过这个数就不再提取，避免刷屏。 */
    static final int MAX_PENDING = 20;

    /** 记忆正文最短、最长长度。 */
    static final int MIN_CONTENT_CHARS = 4;

    static final int MAX_CONTENT_CHARS = 200;

    /** 送进提示词的对话片段上限。 */
    private static final int MAX_INPUT_CHARS = 2000;

    private final ModelSettingsResolver resolver;
    private final MemoryRepository memories;
    private final MemorySettings memorySettings;

    public MemoryExtractionService(
            ModelSettingsResolver resolver,
            MemoryRepository memories,
            MemorySettings memorySettings) {
        this.resolver = resolver;
        this.memories = memories;
        this.memorySettings = memorySettings;
    }

    /**
     * 异步提取：回答结束后调用，不阻塞对话。
     *
     * @param userContent 用户这一轮说的话
     * @param assistantContent 助手的回答
     */
    public void extractAsync(String userId, String userContent, String assistantContent) {
        Thread.ofVirtual()
                .name("memory-extract")
                .start(() ->
                        UserContext.runAs(
                                userId,
                                () -> {
                                    try {
                                        extract(userContent, assistantContent);
                                    } catch (RuntimeException e) {
                                        log.warn("记忆提取失败：{}", e.getMessage());
                                    }
                                }));
    }

    /**
     * 同步提取（测试和后台任务用）。
     *
     * @param userContent 用户这一轮说的话
     * @param assistantContent 助手的回答
     * @return 新存入的待确认记忆条数
     */
    public int extract(String userContent, String assistantContent) {
        if (!memorySettings.isEnabled()) {
            return 0;
        }
        if (userContent == null || userContent.isBlank()) {
            return 0;
        }
        if (memories.countByStatus(MemoryStatus.PENDING) >= MAX_PENDING) {
            return 0;
        }
        String reply = assistantContent == null ? "" : assistantContent;
        String prompt = prompt(truncate(userContent), truncate(reply));
        String raw;
        try {
            raw = chatModel().chat(prompt);
        } catch (RuntimeException e) {
            log.warn("记忆提取调用模型失败：{}", e.getMessage());
            return 0;
        }
        List<Candidate> candidates = parse(raw);
        int saved = 0;
        for (Candidate candidate : candidates) {
            if (saved >= MAX_CANDIDATES) {
                break;
            }
            String content = candidate.content().strip();
            if (content.length() < MIN_CONTENT_CHARS || content.length() > MAX_CONTENT_CHARS) {
                continue;
            }
            if (SensitiveContentFilter.isSensitive(content)) {
                log.debug("跳过一条含敏感信息的记忆");
                continue;
            }
            try {
                if (memories.existsActiveContent(content)) {
                    continue;
                }
                memories.savePending(candidate.kind(), content);
                saved++;
            } catch (MemoryException e) {
                log.warn("保存记忆失败：{}", e.getMessage());
            }
        }
        if (saved > 0) {
            log.info("提取到 {} 条待确认记忆", saved);
        }
        return saved;
    }

    private ChatModel chatModel() {
        ModelSettings settings = resolver.settings();
        ModelProvider provider = resolver.provider();
        return provider.chatModel(settings);
    }

    private static String prompt(String userContent, String assistantContent) {
        return """
        你是一个记忆提取器。从下面这一轮对话里提取值得长期记住的用户信息，只提取用户明确表达或强烈暗示的：
        - 偏好：用户喜欢/讨厌的表达方式、工作习惯等（kind=preference）
        - 事实：用户长期有效的背景信息，例如职业、技术栈、正在做的项目（kind=fact）

        不要提取：临时的任务内容、一次性的问题、助手自己的话、任何密钥或隐私号码。
        最多 %d 条，没有值得记的就返回空数组 []。
        只输出 JSON 数组，不要解释，不要 Markdown 代码块。格式：
        [{"kind":"preference","content":"用户的偏好描述"}]

        对话如下：
        用户：%s
        助手：%s
        """
                .formatted(MAX_CANDIDATES, userContent, assistantContent);
    }

    /** 解析模型输出，容忍代码块包裹和前后废话；解析不了就当作没有。 */
    static List<Candidate> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String text = raw.strip();
        int start = text.indexOf('[');
        int end = text.lastIndexOf(']');
        if (start < 0 || end <= start) {
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(text.substring(start, end + 1));
            List<Candidate> candidates = new ArrayList<>();
            for (JsonNode item : root) {
                String kind = item.path("kind").asText("fact");
                String content = item.path("content").asText("");
                MemoryKind memoryKind =
                        "preference".equalsIgnoreCase(kind)
                                ? MemoryKind.PREFERENCE
                                : MemoryKind.FACT;
                candidates.add(new Candidate(memoryKind, content));
            }
            return candidates;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String truncate(String text) {
        String trimmed = text == null ? "" : text.strip();
        return trimmed.length() <= MAX_INPUT_CHARS
                ? trimmed
                : trimmed.substring(0, MAX_INPUT_CHARS) + "…";
    }

    /** 解析出来的一条候选记忆。 */
    record Candidate(MemoryKind kind, String content) {}
}
