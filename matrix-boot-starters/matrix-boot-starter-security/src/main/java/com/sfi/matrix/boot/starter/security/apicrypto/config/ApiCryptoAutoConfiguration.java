package com.sfi.matrix.boot.starter.security.apicrypto.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.starter.security.apicrypto.advice.ApiCryptoRequestBodyAdvice;
import com.sfi.matrix.boot.starter.security.apicrypto.advice.ApiCryptoResponseBodyAdvice;
import com.sfi.matrix.boot.starter.security.apicrypto.filter.ApiCryptoCleanupFilter;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoNonceStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 接口传输加解密的 MVC 层装配：判定器、请求/响应 Advice、清理 Filter、nonce 去重。
 *
 * <p>仅在 {@code matrix-boot.api-crypto.enabled=true} 时生效。算法能力来自
 * starter-crypto 的 {@code CryptoUtils}（静态工具），本模块只负责在 HTTP 边界挂载
 * 加解密链路——职责与存储加密、认证授权完全分离。</p>
 *
 * @author lianghang
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "matrix-boot.api-crypto", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(ApiCryptoProperties.class)
public class ApiCryptoAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ApiCryptoModeResolver apiCryptoModeResolver(ApiCryptoProperties properties) {
        return new ApiCryptoModeResolver(properties);
    }

    /** nonce 去重：有 Redis 时启用（多实例共享）；缺席时不装配，防重放退化为时间戳窗口。 */
    @Bean
    @ConditionalOnClass(StringRedisTemplate.class)
    @ConditionalOnBean(StringRedisTemplate.class)
    @ConditionalOnMissingBean
    public ApiCryptoNonceStore apiCryptoNonceStore(StringRedisTemplate redisTemplate,
                                                   ApiCryptoProperties properties) {
        return new ApiCryptoNonceStore(redisTemplate, properties.getNonceTtlSeconds());
    }

    @Bean
    @ConditionalOnMissingBean
    public ApiCryptoRequestBodyAdvice apiCryptoRequestBodyAdvice(
            ApiCryptoModeResolver resolver, ObjectMapper objectMapper,
            ApiCryptoProperties properties,
            org.springframework.beans.factory.ObjectProvider<ApiCryptoNonceStore> nonceStore) {
        return new ApiCryptoRequestBodyAdvice(resolver, objectMapper, properties, nonceStore.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public ApiCryptoResponseBodyAdvice apiCryptoResponseBodyAdvice(
            ApiCryptoModeResolver resolver, ObjectMapper objectMapper, ApiCryptoProperties properties) {
        return new ApiCryptoResponseBodyAdvice(resolver, objectMapper, properties);
    }

    @Bean
    public FilterRegistrationBean<ApiCryptoCleanupFilter> apiCryptoCleanupFilter() {
        FilterRegistrationBean<ApiCryptoCleanupFilter> registration =
                new FilterRegistrationBean<>(new ApiCryptoCleanupFilter());
        registration.setOrder(org.springframework.core.Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
