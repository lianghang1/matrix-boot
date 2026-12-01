package com.sfi.matrix.boot.web.apicrypto;

import com.sfi.matrix.boot.core.concurrent.MatrixExecutors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 传输加密上下文的 TTL 透传测试：验证密钥与加密标记随任务提交传递到执行线程。
 *
 * @author lianghang
 */
class ApiCryptoContextTest {

    @AfterEach
    void tearDown() {
        ApiCryptoContext.clear();
    }

    /** 经 MatrixExecutors 包装的线程池：子线程能读到提交时刻的 key 与标记。 */
    @Test
    void contextTransmitsToDecoratedPool() throws Exception {
        ExecutorService rawPool = Executors.newFixedThreadPool(1);
        ExecutorService pool = MatrixExecutors.decorate(rawPool);

        ApiCryptoContext.setSymmetricKey("test-key");
        ApiCryptoContext.markActive();

        AtomicReference<String> seenKey = new AtomicReference<>();
        AtomicBoolean seenActive = new AtomicBoolean();
        pool.submit(() -> {
            seenKey.set(ApiCryptoContext.getSymmetricKey());
            seenActive.set(ApiCryptoContext.isActive());
        }).get(5, TimeUnit.SECONDS);

        assertEquals("test-key", seenKey.get());
        assertTrue(seenActive.get());

        rawPool.shutdownNow();
    }
}
