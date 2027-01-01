package io.a1ex.memory;

import io.a1ex.common.event.AgentStreamEvent.Insight;
import io.a1ex.common.model.*;
import io.a1ex.common.util.SecretMasker;
import java.util.*;
import java.util.regex.Pattern;

public final class PortraitExtractor {
    private record Rule(TraitCategory category, String key, MemoryLayer layer, Pattern pattern) {
        Rule(TraitCategory category, String key, MemoryLayer layer, String expression) {
            this(category, key, layer, Pattern.compile(expression, Pattern.CASE_INSENSITIVE));
        }
    }

    private static final List<Rule> RULES = List.of(
            new Rule(TraitCategory.GOAL, "近期目标", MemoryLayer.SEMANTIC, "我的目标是|我计划|我打算|my goal is|I plan to"),
            new Rule(TraitCategory.HABIT, "生活习惯", MemoryLayer.EPISODIC, "我每天|我通常|我习惯|我每周|I usually|every day I"),
            new Rule(TraitCategory.WORK_STYLE, "协作方式", MemoryLayer.PROCEDURAL, "以后请|请总是|请记住以后|always respond"),
            new Rule(TraitCategory.PREFERENCE, "偏好", MemoryLayer.SEMANTIC, "我喜欢|我更喜欢|我偏好|我不喜欢|I prefer|I like"),
            new Rule(TraitCategory.INTEREST, "兴趣", MemoryLayer.SEMANTIC, "我的爱好是|我对.+感兴趣|my hobby is"),
            new Rule(TraitCategory.IDENTITY, "称呼", MemoryLayer.SEMANTIC, "我叫|请叫我|my name is"));
    private final MemoryService memory;
    private final UserProfileService profile;

    public PortraitExtractor(MemoryService memory, UserProfileService profile) {
        this.memory = memory;
        this.profile = profile;
    }

    public List<Insight> extract(String conversationId, String content) {
        var results = new ArrayList<Insight>();
        if (!SecretMasker.redact(content).equals(content) || content.matches("(?is).*(密码|密钥|验证码|不要记住|do not remember).*")) {
            return results;
        }
        for (String part : content.split("[。！？；，\\n!?;]+|\\.\\s+")) {
            String sentence = part.strip();
            if (sentence.length() > 240 || results.size() >= 6) continue;
            for (var rule : RULES) {
                var match = rule.pattern().matcher(sentence);
                if (!match.find() || match.start() > 10) continue;
                String fact = sentence.substring(match.start());
                var input = new MemoryService.Input(rule.layer(), fact, 4, List.of("自动提炼", rule.key()), false);
                memory.learn(conversationId, input).ifPresent(m -> results.add(new Insight(m.layer(), m.content())));
                profile.observe(rule.category(), rule.key(), fact);
                break;
            }
        }
        return results;
    }
}
