package com.sfi.matrix.boot.starter.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 装配条件测试：验证 {@code matrix-boot.cache.type} 两种形态真正生效。
 *
 * <p>此前 type 是死配置（字段存在但装配代码从不读取），本测试锁住行为防回归。</p>
 *
 * @author lianghang
 */
class CacheAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(CacheAutoConfiguration.class))
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class));

    @Test
    void twoLevelByDefaultShouldAssembleTwoLevelManager() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(CacheManager.class);
            assertThat(context.getBean(CacheManager.class)).isInstanceOf(TwoLevelCacheManager.class);
        });
    }

    @Test
    void caffeineTypeShouldForceLocalCacheEvenWithRedis() {
        runner.withPropertyValues("matrix-boot.cache.type=caffeine").run(context -> {
            assertThat(context).hasSingleBean(CacheManager.class);
            assertThat(context.getBean(CacheManager.class)).isInstanceOf(CaffeineCacheManager.class);
        });
    }

    @Test
    void explicitTwoLevelShouldMatchDefault() {
        runner.withPropertyValues("matrix-boot.cache.type=two-level").run(context -> {
            assertThat(context.getBean(CacheManager.class)).isInstanceOf(TwoLevelCacheManager.class);
        });
    }
}
