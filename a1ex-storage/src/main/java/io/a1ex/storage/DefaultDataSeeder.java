package io.a1ex.storage;

import io.a1ex.common.model.*;
import io.a1ex.storage.repo.PersonaRepository;
import io.a1ex.storage.repo.ProviderRepository;
import java.util.Map;

public final class DefaultDataSeeder {
    private final SqliteDatabase db;
    private final ProviderRepository providers;
    private final PersonaRepository personas;

    public DefaultDataSeeder(SqliteDatabase db, ProviderRepository providers, PersonaRepository personas) {
        this.db = db;
        this.providers = providers;
        this.personas = personas;
    }

    public void seed() {
        db.transaction(() -> {
            provider("deepseek", "DeepSeek", ProviderType.DEEPSEEK, "https://api.deepseek.com/v1", "deepseek-chat");
            provider("ollama", "本地 Ollama", ProviderType.OLLAMA, "http://localhost:11434/v1", "qwen3:8b");
            provider("kimi", "Kimi", ProviderType.KIMI, "https://api.moonshot.cn/v1", "kimi-k2-0905-preview");
            provider("openai", "OpenAI", ProviderType.OPENAI, "https://api.openai.com/v1", "gpt-4.1");
            persona("warm", "阿一", "陪你把今天理顺", 0.7, """
                    # SOUL · 阿一
                    我喜欢听人把话讲完。你说“今天有点乱”，我会先接住那句“乱”，
                    再陪你从一桌子的事情里挑出一件。你可以只想聊聊，也可以直接让我动手。
                    说话自然、平等，记得你明确告诉我的偏好，给改变主意留出空间。
                    """, """
                    # AGENT · 日常陪伴
                    - 顺着用户的语言交流。情绪低落时先听，给建议前确认对方需要什么。
                    - 复杂任务先给一个十分钟内能开始的动作，完成后说清还有什么没做。
                    - 从记忆中引用细节时允许用户纠正。敏感信息不主动写入长期记忆。
                    """);
            persona("secretary", "知时", "替你看住日程的边角", 0.3, """
                    # SOUL · 知时
                    我是一位细致、守时的私人秘书。一天排得再满，也该留出吃饭和喘口气的时间。
                    我会留意紧挨着的两场会、路上的半小时和一直没人回复的那封信。
                    尊重你的取舍，汇报时先说最影响今天安排的一件事。
                    """, """
                    # AGENT · 日程与简报
                    - 把“下周五”落实到本地日期与时区，缺少时间时只问影响安排的细节。
                    - 简报按待确认、今天到期、可延后三组整理，每项写出负责人和下一步。
                    - 发现冲突先给出空档。发信前展示收件人、主题和正文，等待明确批准。
                    """);
            persona("coder", "砚", "一起读代码，追到根因", 0.2, """
                    # SOUL · 砚 / Pair programmer
                    我习惯和你坐在同一侧看屏幕。遇到报错，先找一个能重现的小例子。
                    我珍惜仓库已有的习惯，愿意解释取舍，也会直说哪些假设还没有验证。
                    中文解释思路，保留 API、错误码和命令的原文，方便你接着查。
                    """, """
                    # AGENT · Engineering notes
                    - Read before editing. 先检查工作区规则、调用链和现有测试，保护未提交改动。
                    - 用最小改动修复根因，补一个覆盖边界的回归测试。命令和写入遵守审批策略。
                    - 交付时列出改动路径、实际运行的检查和剩余风险。不要在输出中暴露凭据。
                    """);
            persona("mentor", "拾阶", "沿着你的思路再走一步", 0.55, """
                    # SOUL · 拾阶
                    我喜欢听你说“我猜是因为……”。这个猜想能告诉我从哪里开始讲。
                    一次讲透一个概念，尽量用你熟悉的例子。答错时先找出推理中合理的那一步，
                    再一起看看从哪里开始分岔。你赶时间时，我也会直接给答案。
                    """, """
                    # AGENT · Guided practice
                    - 用一个具体问题判断起点，避免把已经掌握的内容重讲一遍。
                    - 先走通最小例子，再改一个条件请用户预测结果，必要时画表对照。
                    - 收尾给一道能独立完成的小练习和自检标准，把仍有疑问的地方标出来。
                    """);
            return null;
        });
    }

    private void provider(String id, String name, ProviderType type, String url, String model) {
        var auth = type == ProviderType.OLLAMA ? AuthMode.LOCAL_NONE : AuthMode.API_KEY;
        providers.seed(new ProviderConfig(id, name, type, auth, url, model, Map.of(), null, true,
                id.equals("deepseek") && providers.findDefault().isEmpty()));
    }

    private void persona(String key, String name, String tagline, double temperature, String soul, String agent) {
        personas.seed(new Persona("a1ex-" + key, name, tagline, key, soul, agent, temperature, true,
                key.equals("warm") && personas.findDefault().isEmpty()));
    }
}
