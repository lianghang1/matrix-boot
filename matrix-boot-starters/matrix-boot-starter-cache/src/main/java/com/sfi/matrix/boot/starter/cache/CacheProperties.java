package com.sfi.matrix.boot.starter.cache;

import com.sfi.matrix.boot.common.constant.RedisKeys;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 缓存配置属性，绑定前缀 {@code matrix-boot.cache}。
 *
 * <p>{@code type} 决定缓存形态：</p>
 * <ul>
 *   <li>{@code two-level}（默认）：Caffeine L1 + Redis L2；Redis 缺席时自动退化为纯 Caffeine</li>
 *   <li>{@code caffeine}：强制纯 Caffeine 本地缓存，即使 Redis 在场</li>
 * </ul>
 *
 * <p>需要纯 Redis 缓存（无本地 L1）的场景直接用 Spring Boot 原生缓存自动配置，
 * 不引入本 starter——避免「让位给 Boot」式的半成品装配与 {@code @EnableCaching} 冲突。</p>
 *
 * <p>L1 追求低延迟小容量，L2 承担跨实例共享与较长 TTL；L1 容量为所有缓存名共享。</p>
 *
 * @author lianghang
 */
@ConfigurationProperties(prefix = "matrix-boot.cache")
public class CacheProperties {

    /** 缓存形态：two-level（默认）/ caffeine。 */
    private String type = "two-level";

    /** L1 最大条目数（所有缓存名共享的总容量）。 */
    private long l1MaxSize = 4096;

    /** L1 过期时间（秒）。 */
    private long l1TtlSeconds = 60;

    /** L2 过期时间（秒）。 */
    private long l2TtlSeconds = 3600;

    /** Redis key 前缀。 */
    private String keyPrefix = RedisKeys.CACHE;

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public long getL1MaxSize() {
        return l1MaxSize;
    }

    public void setL1MaxSize(long l1MaxSize) {
        this.l1MaxSize = l1MaxSize;
    }

    public long getL1TtlSeconds() {
        return l1TtlSeconds;
    }

    public void setL1TtlSeconds(long l1TtlSeconds) {
        this.l1TtlSeconds = l1TtlSeconds;
    }

    public long getL2TtlSeconds() {
        return l2TtlSeconds;
    }

    public void setL2TtlSeconds(long l2TtlSeconds) {
        this.l2TtlSeconds = l2TtlSeconds;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }
}
