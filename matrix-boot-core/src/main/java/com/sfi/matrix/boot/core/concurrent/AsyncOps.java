package com.sfi.matrix.boot.core.concurrent;

import com.sfi.matrix.boot.core.util.SpringContextHolder;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 异步编排门面：业务侧做并行/组合的静态出口，屏蔽线程池 Bean 名与超时兜底样板。
 *
 * <p>框架预置业务并行池 {@code matrixBizExecutor}（带 {@code TraceTaskDecorator}，
 * LoginContext / MDC traceId 自动透传）。业务方无需 {@code @Resource} 注入线程池——
 * 直接 {@code AsyncOps.supply(() -> ...)} 即可，池名、上下文透传、超时降级全收口在此。</p>
 *
 * <p>规约：
 * <ul>
 *   <li>发完不管的副动作（日志/痕迹/通知）用 {@code @Async}，不是本类；</li>
 *   <li>本类用于「方法内并行取结果 / 多任务组合」，返回的 Future 必须设超时——
 *       {@link #await} 已内置，直接 {@code get()} 的调用方自行负责；</li>
 *   <li>子任务事务与提交线程无关，需要事务的在任务内部自行开启。</li>
 * </ul>
 *
 * @author lianghang
 */
public final class AsyncOps {

    /** 框架预置业务并行池的 Bean 名（matrix-boot-web 装配，带上下文透传装饰器）。 */
    public static final String DEFAULT_POOL = "matrixBizExecutor";

    private AsyncOps() {
    }

    /** 提交有返回值任务到默认业务池，返回可编排的 Future。 */
    public static <T> CompletableFuture<T> supply(Supplier<T> task) {
        return supply(task, DEFAULT_POOL);
    }

    /** 提交有返回值任务到指定 Bean 名的线程池。 */
    public static <T> CompletableFuture<T> supply(Supplier<T> task, String executorName) {
        return CompletableFuture.supplyAsync(task, SpringContextHolder.<Executor>getBean(executorName));
    }

    /** 提交无返回值任务到默认业务池。 */
    public static CompletableFuture<Void> run(Runnable task) {
        return run(task, DEFAULT_POOL);
    }

    /** 提交无返回值任务到指定 Bean 名的线程池。 */
    public static CompletableFuture<Void> run(Runnable task, String executorName) {
        return CompletableFuture.runAsync(task, SpringContextHolder.<Executor>getBean(executorName));
    }

    /** 并行跑多个任务，全部完成后按入参顺序返回结果列表（单个失败即整体失败）。 */
    public static <T> CompletableFuture<List<T>> all(List<Supplier<T>> tasks) {
        List<CompletableFuture<T>> futures = tasks.stream()
                .map(AsyncOps::supply)
                .collect(Collectors.toList());
        CompletableFuture<Void> all = CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
        return all.thenApply(v -> futures.stream()
                .map(CompletableFuture::join)
                .collect(Collectors.toList()));
    }

    /** 等待结果并内置超时降级：超时或异常返回 fallback，不向外抛。 */
    public static <T> T await(CompletableFuture<T> future, long timeout, TimeUnit unit, T fallback) {
        try {
            return future.get(timeout, unit);
        } catch (Exception e) {
            future.cancel(true);
            return fallback;
        }
    }

    /** 秒版 await，省去每次写 TimeUnit.SECONDS。 */
    public static <T> T awaitSeconds(CompletableFuture<T> future, long timeoutSeconds, T fallback) {
        return await(future, timeoutSeconds, TimeUnit.SECONDS, fallback);
    }
}
