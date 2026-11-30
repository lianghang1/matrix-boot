package com.sfi.matrix.boot.starter.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.support.AbstractValueAdaptingCache;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * 两级缓存实现：L1 为进程内 Caffeine，L2 为跨实例共享的 Redis。
 *
 * <p>读路径按 L1 → L2 → loader 逐层回源，L2 命中后回填 L1；L2 JSON 带 {@code @class}
 * 类型标识（见 {@link TwoLevelCacheManager}），命中恢复业务原类型。写路径直写 L2 并
 * 失效本实例 L1，其他实例依赖 TTL 收敛，因此并非强一致——适合字典、配置类读多写少
 * 的数据，强一致场景请直接使用 Redis 或在业务层做双删。</p>
 *
 * <p>不缓存 null（{@code allowNull=false}）；序列化/Redis 故障按未命中处理并告警，
 * 不向业务抛异常，保证缓存故障不阻断主流程。</p>
 *
 * @author lianghang
 */
public class TwoLevelCache extends AbstractValueAdaptingCache {

    private static final Logger log = LoggerFactory.getLogger(TwoLevelCache.class);

    private final String name;
    private final Cache<String, Object> l1;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final String keyPrefix;
    private final Duration l2Ttl;

    TwoLevelCache(String name, Cache<String, Object> l1,
                  StringRedisTemplate redisTemplate, ObjectMapper objectMapper,
                  String keyPrefix, Duration l2Ttl) {
        super(false);
        this.name = name;
        this.l1 = l1;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.keyPrefix = keyPrefix;
        this.l2Ttl = l2Ttl;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Object getNativeCache() {
        return this;
    }

    @Override
    protected Object lookup(Object key) {
        String k = key(key);
        Object hit = l1.getIfPresent(k);
        if (hit != null) {
            return hit;
        }
        String json;
        try {
            json = redisTemplate.opsForValue().get(k);
        } catch (Exception e) {
            log.warn("[cache] 缓存 {} 读 L2 失败（按未命中处理）: {}", name, e.getMessage());
            return null;
        }
        if (json == null) {
            return null;
        }
        try {
            Object value = objectMapper.readValue(json, Object.class);
            l1.put(k, value);
            return value;
        } catch (Exception e) {
            log.warn("[cache] 缓存 {} L2 值反序列化失败（按未命中处理）: {}", name, e.getMessage());
            return null;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(Object key, Callable<T> valueLoader) {
        Object cached = lookup(key);
        if (cached != null) {
            return (T) fromStoreValue(cached);
        }
        try {
            T value = valueLoader.call();
            put(key, value);
            return value;
        } catch (Exception e) {
            throw new ValueRetrievalException(key, valueLoader, e);
        }
    }

    @Override
    public void put(Object key, Object value) {
        if (value == null) {
            return;
        }
        String k = key(key);
        try {
            redisTemplate.opsForValue().set(k, objectMapper.writeValueAsString(value), l2Ttl);
            l1.put(k, value);
        } catch (Exception e) {
            log.warn("[cache] 缓存 {} 写 L2 失败（本次未落 L1）: {}", name, e.getMessage());
        }
    }

    @Override
    public void evict(Object key) {
        String k = key(key);
        try {
            redisTemplate.delete(k);
        } catch (Exception e) {
            log.warn("[cache] 缓存 {} 删除 L2 key 失败: {}", name, e.getMessage());
        }
        l1.invalidate(k);
    }

    /**
     * 本缓存名全清：SCAN 删除本前缀全部 L2 key，并精准失效 L1 中本缓存名的条目。
     *
     * <p>SCAN 游标分批不阻塞 Redis 主线程；Redis 故障时仅告警，L1 失效照常完成，
     * 与「缓存故障不阻断主流程」语义一致。</p>
     */
    @Override
    public void clear() {
        String pattern = keyPrefix + name + ":*";
        Set<String> keys = new HashSet<>();
        try {
            redisTemplate.execute((RedisCallback<Void>) connection -> {
                try (Cursor<byte[]> cursor = connection.scan(
                        ScanOptions.scanOptions().match(pattern).count(200).build())) {
                    while (cursor.hasNext()) {
                        keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                    }
                }
                return null;
            });
            if (!keys.isEmpty()) {
                redisTemplate.delete(keys);
            }
        } catch (Exception e) {
            log.warn("[cache] 缓存 {} 清理 L2 失败（L1 仍会失效）: {}", name, e.getMessage());
        }
        String ownPrefix = keyPrefix + name + ":";
        l1.asMap().keySet().removeIf(k -> k.startsWith(ownPrefix));
    }

    private String key(Object key) {
        return keyPrefix + name + ":" + key;
    }
}
