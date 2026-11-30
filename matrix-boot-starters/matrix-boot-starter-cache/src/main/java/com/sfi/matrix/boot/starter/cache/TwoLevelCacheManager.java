package com.sfi.matrix.boot.starter.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.sfi.matrix.boot.common.util.JsonUtils;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 两级缓存管理器，按缓存名懒创建并复用 {@link TwoLevelCache} 实例。
 *
 * <p>所有缓存共享同一套 L1（Caffeine）、Redis 客户端与 L2 TTL，仅以缓存名区分
 * key 空间；实例按名去重缓存于 {@code ConcurrentHashMap}，避免重复构建。</p>
 *
 * <p>L2 序列化使用 {@link JsonUtils#buildTypedMapper} 构建的专用 mapper（copy 自
 * 注入实例，不污染共享配置），JSON 带 {@code @class} 类型标识——L2 命中反序列化时
 * 恢复业务原类型，避免 POJO 缓存命中后变成 {@code LinkedHashMap} 导致强转失败。</p>
 *
 * @author lianghang
 */
public class TwoLevelCacheManager implements CacheManager {

    private final ConcurrentMap<String, org.springframework.cache.Cache> caches = new ConcurrentHashMap<>();

    private final Cache<String, Object> l1;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final String keyPrefix;
    private final Duration l2Ttl;

    public TwoLevelCacheManager(Cache<String, Object> l1,
                                StringRedisTemplate redisTemplate,
                                ObjectMapper objectMapper,
                                String keyPrefix,
                                Duration l2Ttl) {
        this.l1 = l1;
        this.redisTemplate = redisTemplate;
        this.objectMapper = JsonUtils.buildTypedMapper(objectMapper);
        this.keyPrefix = keyPrefix;
        this.l2Ttl = l2Ttl;
    }

    @Override
    public org.springframework.cache.Cache getCache(String name) {
        return caches.computeIfAbsent(name,
                n -> new TwoLevelCache(n, l1, redisTemplate, objectMapper, keyPrefix, l2Ttl));
    }

    @Override
    public Collection<String> getCacheNames() {
        return Collections.unmodifiableSet(caches.keySet());
    }
}
