package com.sfi.matrix.boot.core.concurrent;

import com.alibaba.ttl.TransmittableThreadLocal;
import com.sfi.matrix.boot.core.util.SpringContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AsyncOps 测试：默认/指定池提交、TTL 上下文透传、all 聚合顺序、await 超时降级。
 *
 * @author lianghang
 */
class AsyncOpsTest {

    private AnnotationConfigApplicationContext context;
    private ExecutorService rawPool;

    @BeforeEach
    void setUp() {
        rawPool = Executors.newFixedThreadPool(2);
        ExecutorService ttlPool = MatrixExecutors.decorate(rawPool);
        context = new AnnotationConfigApplicationContext();
        // 以约定名注册 TTL 包装池，AsyncOps 经 SpringContextHolder 按名取
        context.getBeanFactory().registerSingleton(AsyncOps.DEFAULT_POOL, ttlPool);
        context.getBeanFactory().registerSingleton("otherPool", ttlPool);
        context.register(SpringContextHolder.class);
        context.refresh();
    }

    @AfterEach
    void tearDown() {
        context.close();
        rawPool.shutdownNow();
    }

    @Test
    void supplyUsesDefaultPoolAndReturnsValue() throws Exception {
        CompletableFuture<Integer> f = AsyncOps.supply(() -> 40 + 2);
        assertEquals(42, f.get(5, TimeUnit.SECONDS));
    }

    @Test
    void supplyWithNamedPoolWorks() throws Exception {
        CompletableFuture<String> f = AsyncOps.supply(() -> "ok", "otherPool");
        assertEquals("ok", f.get(5, TimeUnit.SECONDS));
    }

    @Test
    void runExecutesSideEffect() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        AsyncOps.run(() -> seen.set("done")).get(5, TimeUnit.SECONDS);
        assertEquals("done", seen.get());
    }

    @Test
    void allAggregatesInInputOrder() throws Exception {
        CompletableFuture<List<Integer>> f = AsyncOps.all(Arrays.asList(
                () -> 1, () -> 2, () -> 3));
        assertEquals(Arrays.asList(1, 2, 3), f.get(5, TimeUnit.SECONDS));
    }

    @Test
    void ttlContextIsTransmitted() throws Exception {
        TransmittableThreadLocal<String> holder = new TransmittableThreadLocal<>();
        holder.set("tenant-A");
        AtomicReference<String> seen = new AtomicReference<>("unset");
        AsyncOps.run(() -> seen.set(holder.get())).get(5, TimeUnit.SECONDS);
        assertEquals("tenant-A", seen.get());
        holder.remove();
    }

    @Test
    void awaitReturnsFallbackOnTimeout() throws Exception {
        CompletableFuture<String> slow = AsyncOps.supply(() -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "late";
        });
        String result = AsyncOps.awaitSeconds(slow, 1, "fallback");
        assertEquals("fallback", result);
        assertTrue(slow.isCancelled());
    }

    @Test
    void awaitReturnsFallbackOnException() throws Exception {
        CompletableFuture<String> failing = AsyncOps.supply(() -> {
            throw new IllegalStateException("boom");
        });
        String result = AsyncOps.awaitSeconds(failing, 2, "fallback");
        assertEquals("fallback", result);
    }

    @Test
    void awaitReturnsRealValue() throws Exception {
        CompletableFuture<String> ok = AsyncOps.supply(() -> "value");
        assertEquals("value", AsyncOps.awaitSeconds(ok, 2, "fallback"));
    }
}
