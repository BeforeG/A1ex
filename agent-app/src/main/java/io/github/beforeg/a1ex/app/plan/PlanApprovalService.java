package io.github.beforeg.a1ex.app.plan;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 计划的用户确认。
 *
 * <p>流程和工具确认一样：对话线程挂起一个 {@link CompletableFuture}，把 planId 推给前端；用户点「开始执行/取消」后 调用 {@link #resolve}
 * 完成它。同一个 planId 只认第一次决定。
 */
@Service
public class PlanApprovalService {

    private static final Logger log = LoggerFactory.getLogger(PlanApprovalService.class);

    /** 等用户确认最多多久，超时按取消处理。 */
    private static final Duration TIMEOUT = Duration.ofMinutes(5);

    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    /**
     * 发起一次计划确认。
     *
     * @param conversationId 会话
     * @param plan 待确认的计划
     * @return 请求 id 与等待结果的 future
     */
    public Request request(String conversationId, Plan plan) {
        String requestId = UUID.randomUUID().toString();
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        pending.put(requestId, new Pending(conversationId, decision));
        log.info("计划等待用户确认，requestId={}，{}", requestId, plan.summary());
        return new Request(requestId, plan, decision);
    }

    /**
     * 用户做出决定。
     *
     * @param requestId 请求 id
     * @param approved 是否开始执行
     * @return 这次决定真的生效了才返回 {@code true}
     */
    public boolean resolve(String requestId, boolean approved) {
        Pending approval = pending.remove(requestId);
        return approval != null && approval.decision().complete(approved);
    }

    /** 清理某个会话所有等待中的确认（停止生成时调用），全部按取消处理。 */
    public int cancelAll(String conversationId) {
        int cancelled = 0;
        for (Map.Entry<String, Pending> entry : pending.entrySet()) {
            if (entry.getValue().conversationId().equals(conversationId)
                    && pending.remove(entry.getKey(), entry.getValue())) {
                entry.getValue().decision().complete(false);
                cancelled++;
            }
        }
        return cancelled;
    }

    /**
     * 等用户决定。
     *
     * @param request 确认请求
     * @return 开始执行返回 {@code true}；拒绝、超时或中断返回 {@code false}
     */
    public boolean await(Request request) {
        try {
            return request.decision().get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            pending.remove(request.requestId());
            log.warn("等待计划确认超时，按取消处理：{}", request.requestId());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pending.remove(request.requestId());
            return false;
        } catch (ExecutionException e) {
            return false;
        }
    }

    /**
     * 一次计划确认请求。
     *
     * @param requestId 请求 id
     * @param plan 计划
     * @param decision 用户决定
     */
    public record Request(String requestId, Plan plan, CompletableFuture<Boolean> decision) {}

    private record Pending(String conversationId, CompletableFuture<Boolean> decision) {}
}
