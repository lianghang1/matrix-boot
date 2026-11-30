package com.sfi.matrix.boot.starter.security.apicrypto.support;

import com.sfi.matrix.boot.common.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * 防重放 nonce 去重（Redis 实现）。
 *
 * <p>nonce 放 Redis 共享，多实例部署时任一实例收过的 nonce 其他实例也认——
 * 本地缓存做不到这点。setIfAbsent 原子写入，返回 false 即重复请求（重放），直接拒绝。</p>
 *
 * <p>仅在 classpath 有 StringRedisTemplate 且启用 api-crypto 时装配；Redis 缺席时
 * 不装配，防重放退化为仅时间戳窗口校验（仍挡窗口外重放，窗口内靠时间戳+密钥唯一性）。</p>
 *
 * @author lianghang
 */
public class ApiCryptoNonceStore {

    private static final Logger log = LoggerFactory.getLogger(ApiCryptoNonceStore.class);
    private static final String NONCE_PREFIX = "matrix:api-crypto:nonce:";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public ApiCryptoNonceStore(StringRedisTemplate redisTemplate, long ttlSeconds) {
        this.redisTemplate = redisTemplate;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    /**
     * 尝试占用一个 nonce。
     *
     * @return true 首次出现（放行）；false 已存在（重放，拒绝）
     */
    public boolean tryOccupy(String nonce) {
        if (StringUtils.isBlank(nonce)) {
            return false;
        }
        try {
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(NONCE_PREFIX + nonce, "1", ttl);
            return Boolean.TRUE.equals(ok);
        } catch (Exception e) {
            // Redis 故障 fail-open：防重放降级，但请求本身仍可正常解密处理。
            // 不因为 Redis 抖动阻断全部加密接口；日志告警由调用方关注。
            log.warn("[api-crypto] nonce 去重写入 Redis 失败，本次跳过重放校验: {}", e.getMessage());
            return true;
        }
    }
}
