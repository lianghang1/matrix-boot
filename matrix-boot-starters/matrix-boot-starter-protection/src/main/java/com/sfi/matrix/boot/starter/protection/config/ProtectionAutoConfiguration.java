package com.sfi.matrix.boot.starter.protection.config;

import com.sfi.matrix.boot.starter.protection.core.AbuseGuard;
import com.sfi.matrix.boot.starter.protection.idempotent.IdempotentAspect;
import com.sfi.matrix.boot.starter.protection.identity.RequestIdentity;
import com.sfi.matrix.boot.starter.protection.lock.DistributedLockAspect;
import com.sfi.matrix.boot.starter.protection.core.RedisLockUtil;
import com.sfi.matrix.boot.starter.protection.ratelimit.RateLimitAspect;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 服务保护能力的自动装配类。
 *
 * <p>集中装配限流、幂等、分布式锁三个切面及其依赖的 RedisLockUtil——
 * 引入即生效，业务侧只需打注解，无需手动注册 Bean。</p>
 *
 * <p>类路径无 Redis（如 server-lite 单机零依赖运行）时本装配整体跳过，
 * 各切面 Bean 不注册——限流/幂等/锁注解静默不生效，业务侧无需改动。</p>
 *
 * @author lianghang
 */
@Configuration
@ConditionalOnClass(name = "org.springframework.data.redis.core.StringRedisTemplate")
public class ProtectionAutoConfiguration {

    @Bean
    public RedisLockUtil redisLockUtil(StringRedisTemplate redisTemplate) {
        return new RedisLockUtil(redisTemplate);
    }

    @Bean
    public RequestIdentity requestIdentity() {
        return new RequestIdentity();
    }

    @Bean
    public AbuseGuard abuseGuard(StringRedisTemplate redisTemplate) {
        return new AbuseGuard(redisTemplate);
    }

    @Bean
    public RateLimitAspect rateLimitAspect(StringRedisTemplate redisTemplate, RequestIdentity requestIdentity) {
        return new RateLimitAspect(redisTemplate, requestIdentity);
    }

    @Bean
    public IdempotentAspect idempotentAspect(StringRedisTemplate redisTemplate, RequestIdentity requestIdentity) {
        return new IdempotentAspect(redisTemplate, requestIdentity);
    }

    @Bean
    public DistributedLockAspect distributedLockAspect(RedisLockUtil lockUtil) {
        return new DistributedLockAspect(lockUtil);
    }
}
