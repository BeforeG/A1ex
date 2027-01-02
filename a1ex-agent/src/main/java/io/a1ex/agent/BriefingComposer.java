package io.a1ex.agent;

import dev.langchain4j.data.message.*;
import io.a1ex.common.model.*;
import io.a1ex.llm.*;
import io.a1ex.memory.UserProfileService;
import io.a1ex.rag.HybridRagService;
import io.a1ex.storage.ProviderCredentials;
import io.a1ex.storage.repo.ProviderRepository;
import io.a1ex.tools.LifeSecretaryService;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class BriefingComposer {
    private static final DateTimeFormatter ALARM_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);
    private final LifeSecretaryService life;
    private final UserProfileService profile;
    private final HybridRagService rag;
    private final ProviderRepository providers;
    private final ProviderCredentials credentials;
    private final LlmClient client;
    private final ModelProfileRegistry models;

    public BriefingComposer(LifeSecretaryService life, UserProfileService profile, HybridRagService rag,
                            ProviderRepository providers, ProviderCredentials credentials,
                            LlmClient client, ModelProfileRegistry models) {
        this.life = life;
        this.profile = profile;
        this.rag = rag;
        this.providers = providers;
        this.credentials = credentials;
        this.client = client;
        this.models = models;
    }

    public record Composition(String text, boolean fallback) {}

    public Composition compose(ScheduledTask task, LocalDate today) {
        return compose(task, today, ZoneId.systemDefault());
    }

    public Composition compose(ScheduledTask task, LocalDate today, ZoneId zone) {
        String local = local(task, today, zone);
        var fallback = new Composition(local, true);
        var selected = task.providerId() == null ? providers.findDefault() : providers.find(task.providerId());
        if (selected.isEmpty() || !selected.get().enabled()) return fallback;
        var provider = selected.get();
        try {
            var secret = credentials.get(provider.id());
            if (provider.authMode() == AuthMode.API_KEY && secret.apiKey().isBlank()) return fallback;
            var profile = models.resolve(provider, task.modelId());
            var request = new LlmClient.Request(provider, profile, List.of(
                    SystemMessage.from("根据用户要求和本地资料撰写简洁的 Markdown 简报。保留具体日期和金额，不虚构事实。"),
                    UserMessage.from(AdaptiveContextManager.trim(local, Math.min(12000, profile.softThreshold())))), List.of());
            String result = client.complete(request);
            if (result != null && !result.isBlank()) return new Composition(result, false);
        } catch (java.util.concurrent.CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException ignored) {
            // No provider diagnostics or credentials are embedded in the local briefing.
        }
        return fallback;
    }

    private String local(ScheduledTask task, LocalDate today, ZoneId zone) {
        var out = new StringBuilder("# ").append(task.name()).append(" · ").append(today)
                .append("\n\n").append(task.prompt()).append("\n\n## 接下来可以做什么\n");
        var plans = life.plans().stream().filter(p -> p.progress() < 100)
                .sorted(Comparator.comparing(p -> p.plan().targetDate(), Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(6).toList();
        if (plans.isEmpty()) out.append("- 目前没有未完成的计划。可以给今天留一段不安排任务的时间。\n");
        for (var p : plans) {
            out.append("- **").append(p.plan().title()).append("**（").append(p.progress()).append("%）");
            var due = p.plan().targetDate();
            if (due != null) out.append(due.isBefore(today) ? " 已逾期 " : " 截止 ").append(due);
            p.items().stream().filter(i -> !i.done()).findFirst().ifPresent(i -> out.append("，下一步：").append(i.title()));
            out.append("\n");
        }
        life.alarms().stream().filter(a -> Set.of("ACTIVE", "SNOOZED").contains(a.status())).limit(4)
                .forEach(a -> out.append("- 提醒：").append(a.title()).append(" · ")
                        .append(ALARM_TIME.format(a.triggerAt().atZone(zone))).append("\n"));
        out.append("\n## 关注的价格\n");
        var prices = life.prices();
        if (prices.isEmpty()) out.append("暂无跟踪商品。\n");
        prices.stream().limit(5).forEach(p -> out.append("- ").append(p.watch().productName())
                .append(" · 最低有货报价 ").append(Objects.toString(p.lowestPrice(), "暂无"))
                .append("，目标 ").append(p.watch().targetPrice()).append(' ').append(p.watch().currency())
                .append(p.targetReached() ? "（已达到目标）" : "").append("\n"));
        out.append("\n## 可用资料\n");
        var collections = rag.listCollections().stream().filter(c -> c.collection().workspaceId() == null
                || c.collection().workspaceId().equals(task.workspaceId())).limit(6).toList();
        if (collections.isEmpty()) out.append("还没有关联的知识库。\n");
        collections.forEach(c -> out.append("- ").append(c.collection().name()).append(" · ")
                .append(c.documentCount()).append(" 份文档\n"));
        return out.append("\n").append(profile.getProfile().summaryMarkdown()).toString();
    }
}
