package io.github.beforeg.a1ex.app.plan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.model.chat.ChatModel;
import io.github.beforeg.a1ex.app.chat.ModelSettingsResolver;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 让模型把用户请求拆成结构化计划。
 *
 * <p>输出必须是 JSON：{@code {"goal":"...","steps":["..."]}}。计划不合法（不是 JSON、步骤为空、条数超限、某步太长）会重试一次； 两次都不合法就抛
 * {@link PlanException}，由上层把错误如实告诉用户，而不是硬着头皮执行。
 */
@Service
public class PlanService {

    private static final Logger log = LoggerFactory.getLogger(PlanService.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 生成计划最多尝试几次（首次 + 重试一次）。 */
    static final int MAX_ATTEMPTS = 2;

    /** 目标与单步的长度限制。 */
    private static final int MAX_GOAL_CHARS = 200;

    private static final int MAX_STEP_CHARS = 120;

    private final ModelSettingsResolver resolver;

    public PlanService(ModelSettingsResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * 生成并校验一份计划。
     *
     * @param request 用户的原始请求
     * @return 合法计划
     * @throws PlanException 两次都拿不到合法计划
     */
    public Plan generate(String request) {
        ChatModel model = resolver.provider().chatModel(resolver.settings());
        PlanException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            String raw;
            try {
                raw = model.chat(prompt(request, attempt));
            } catch (RuntimeException e) {
                last = new PlanException("生成计划失败：" + e.getMessage());
                log.warn("生成计划失败（第 {} 次）：{}", attempt, e.getMessage());
                continue;
            }
            Plan plan = parse(raw);
            if (plan != null) {
                return plan;
            }
            last = new PlanException("模型返回的计划格式无效");
            log.warn("模型返回的计划格式无效（第 {} 次），原始输出：{}", attempt, summarize(raw));
        }
        throw new PlanException(last == null ? "模型没有给出有效的计划" : last.getMessage() + "，已重试一次");
    }

    private static String prompt(String request, int attempt) {
        String retry = attempt == 1 ? "" : "\n上一次的输出无法解析。请严格只输出 JSON，不要 Markdown 代码块、不要解释。";
        return """
        你是任务规划器。把用户的请求拆成 3~%d 个按顺序执行的步骤，每步一句话、具体可执行。
        只输出 JSON，不要解释，不要 Markdown 代码块。格式：
        {"goal":"一句话目标","steps":["第一步","第二步"]}%s

        用户请求：
        %s
        """
                .formatted(Plan.MAX_STEPS, retry, request);
    }

    /** 解析模型输出，容忍代码块包裹和前后废话；任何一项不合法就返回 null。 */
    static Plan parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.strip();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            JsonNode root = MAPPER.readTree(text.substring(start, end + 1));
            String goal = root.path("goal").asText("").strip();
            if (goal.length() < 2 || goal.length() > MAX_GOAL_CHARS) {
                return null;
            }
            JsonNode stepsNode = root.path("steps");
            if (!stepsNode.isArray() || stepsNode.isEmpty() || stepsNode.size() > Plan.MAX_STEPS) {
                return null;
            }
            List<String> steps = new ArrayList<>(stepsNode.size());
            for (JsonNode step : stepsNode) {
                String title = step.asText("").strip();
                if (title.length() < 2 || title.length() > MAX_STEP_CHARS) {
                    return null;
                }
                steps.add(title);
            }
            return new Plan(goal, List.copyOf(steps));
        } catch (Exception e) {
            return null;
        }
    }

    private static String summarize(String raw) {
        if (raw == null) {
            return "null";
        }
        String flat = raw.strip().replaceAll("\\s+", " ");
        return flat.length() <= 120 ? flat : flat.substring(0, 120) + "…";
    }
}
