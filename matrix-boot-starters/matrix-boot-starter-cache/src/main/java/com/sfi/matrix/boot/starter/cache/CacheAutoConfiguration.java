package com.sfi.matrix.boot.starter.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * 缓存自动装配器，按 {@code matrix-boot.cache.type} 决定缓存形态：
 *
 * <ul>
 *   <li>{@code two-level}（默认）+ Redis 在场 → Caffeine L1 + Redis L2 两级缓存</li>
 *   <li>{@code two-level}（默认）+ Redis 缺席 → 退化为纯 Caffeine 本地缓存</li>
 *   <li>{@code caffeine} → 强制纯 Caffeine，即使 Redis 在场</li>
 * </ul>
 *
 * <p>需要纯 Redis 缓存（无本地 L1）的场景直接用 Spring Boot 原生缓存自动配置，
 * 不引入本 starter——避免「让位给 Boot」式半成品装配与 {@code @EnableCaching} 冲突。</p>
 *
 * <p>所有分支都仅在容器中尚无 {@code CacheManager} 时生效，业务方可自行注册覆盖。
 * 两级缓存用 {@code buildTypedMapper} 为 L2 JSON 写入 {@code @class} 类型标识，
 * 命中后恢复业务原类型；读写异常按未命中处理并记录告警，不阻断主流程——
 * 适合字典、配置类读多写少数据，强一致场景请勿依赖。</p>
 *
 * @author lianghang
 */
@AutoConfiguration
@EnableCaching
@EnableConfigurationProperties(CacheProperties.class)
public class CacheAutoConfiguration {

    private static final String TYPE = "matrix-boot.cache.type";

    /** two-level（默认）+ Redis 在场：Caffeine L1 + Redis L2 */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = TYPE, havingValue = "two-level", matchIfMissing = true)
    @ConditionalOnClass(name = "org.springframework.data.redis.core.StringRedisTemplate")
    static class TwoLevelConfiguration {

        @Bean
        @ConditionalOnMissingBean(CacheManager.class)
        public CacheManager twoLevelCacheManager(StringRedisTemplate redisTemplate,
                                                 ObjectMapper objectMapper,
                                                 CacheProperties properties) {
            return new TwoLevelCacheManager(
                    Caffeine.<String, Object>newBuilder()
                            .maximumSize(properties.getL1MaxSize())
                            .expireAfterWrite(Duration.ofSeconds(properties.getL1TtlSeconds()))
                            .build(),
                    redisTemplate, objectMapper,
                    properties.getKeyPrefix(),
                    Duration.ofSeconds(properties.getL2TtlSeconds()));
        }
    }

    /** two-level（默认）但 Redis 缺席：退化为纯 Caffeine 本地缓存（单机语义） */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = TYPE, havingValue = "two-level", matchIfMissing = true)
    @ConditionalOnMissingClass("org.springframework.data.redis.core.StringRedisTemplate")
    static class RedisAbsentConfiguration {

        @Bean
        @ConditionalOnMissingBean(CacheManager.class)
        public CacheManager caffeineCacheManager(CacheProperties properties) {
            return newLocalCacheManager(properties);
        }
    }

    /** caffeine：强制纯 Caffeine 本地缓存，即使 Redis 在场 */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = TYPE, havingValue = "caffeine")
    static class CaffeineOnlyConfiguration {

        @Bean
        @ConditionalOnMissingBean(CacheManager.class)
        public CacheManager caffeineCacheManager(CacheProperties properties) {
            return newLocalCacheManager(properties);
        }
    }

    /**
     * 纯 Caffeine 缓存管理器。刻意不调用 {@code setCacheNames}——
     * 设空集合会关闭按名动态创建，导致 {@code @Cacheable} 找不到缓存。
     */
    private static CaffeineCacheManager newLocalCacheManager(CacheProperties properties) {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(properties.getL1MaxSize())
                .expireAfterWrite(Duration.ofSeconds(properties.getL1TtlSeconds())));
        return manager;
    }
}
