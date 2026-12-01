package io.github.beforeg.a1ex.app.tool;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 工具调用的用户确认。
 *
 * <p>流程：Agent 循环挂起一个 {@link CompletableFuture}，把 requestId 推给前端；用户点「允许/拒绝」后调用 {@link #resolve}
 * 完成它。同一 requestId 只认第一次：重复确认（双击、重放）不会让工具执行两次。
 */
@Service
public class ToolApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ToolApprovalService.class);

    /** 等用户确认最多多久，超时按拒绝处理。 */
    private static final Duration TIMEOUT = Duration.ofMinutes(5);

    private final Map<String, PendingApproval> pending = new ConcurrentHashMap<>();

    /**
     * 发起一个需要确认的请求。
     *
     * @param conversationId 会话
     * @param toolName 工具名
     * @param arguments 参数 JSON（展示给用户）
     * @return 请求 id 与等待结果的 future
     */
    public Request request(String conversationId, String toolName, String arguments) {
        String requestId = UUID.randomUUID().toString();
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        pending.put(requestId, new PendingApproval(conversationId, toolName, arguments, decision));
        log.info("工具 {} 等待用户确认，requestId={}", toolName, requestId);
        return new Request(requestId, decision);
    }

    /**
     * 用户做出决定。
     *
     * @param requestId 请求 id
     * @param approved 是否允许
     * @return 这次调用真的生效了才返回 {@code true}；重复确认或请求不存在返回 {@code false}
     */
    public boolean resolve(String requestId, boolean approved) {
        PendingApproval approval = pending.remove(requestId);
        if (approval == null) {
            return false;
        }
        return approval.decision().complete(approved);
    }

    /** 是否有等待中的确认。 */
    public boolean hasPending(String requestId) {
        return pending.containsKey(requestId);
    }

    /** 清理某个会话所有等待中的确认（用户停止生成时调用），全部按拒绝处理。 */
    public int cancelAll(String conversationId) {
        int cancelled = 0;
        for (Map.Entry<String, PendingApproval> entry : pending.entrySet()) {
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
     * @param request 请求
     * @return 允许返回 {@code true}；超时或拒绝返回 {@code false}
     */
    public boolean await(Request request) {
        try {
            return request.decision().get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            pending.remove(request.requestId());
            log.warn("等待用户确认超时，按拒绝处理：{}", request.requestId());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pending.remove(request.requestId());
            return false;
        } catch (java.util.concurrent.ExecutionException e) {
            return false;
        }
    }

    /**
     * 一个确认请求。
     *
     * @param requestId 请求 id
     * @param decision 用户决定
     */
    public record Request(String requestId, CompletableFuture<Boolean> decision) {}

    private record PendingApproval(
            String conversationId,
            String toolName,
            String arguments,
            CompletableFuture<Boolean> decision) {}
}
