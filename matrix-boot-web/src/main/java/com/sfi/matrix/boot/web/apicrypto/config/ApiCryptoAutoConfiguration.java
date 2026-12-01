package com.sfi.matrix.boot.web.apicrypto.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.web.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.web.apicrypto.advice.ApiCryptoRequestBodyAdvice;
import com.sfi.matrix.boot.web.apicrypto.advice.ApiCryptoResponseBodyAdvice;
import com.sfi.matrix.boot.web.apicrypto.filter.ApiCryptoCleanupFilter;
import com.sfi.matrix.boot.web.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.web.apicrypto.support.ApiCryptoNonceStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 接口传输加解密的 MVC 层装配：判定器、请求/响应 Advice、清理 Filter、nonce 去重。
 *
 * <p>仅在 {@code matrix-boot.api-crypto.enabled=true} 时生效。判定与加解密挂在
 * {@code RequestBodyAdvice/ResponseBodyAdvice}（Spring MVC 已解析好方法注解，零偏差），
 * CleanupFilter 只做 ThreadLocal 兜底清理。算法能力来自 CryptoUtils 静态工具。</p>
 *
 * <p>结构对齐主流开源项目与本框架 ce446d0 之前的历史实现——不在 Filter 阶段反射
 * 解析 HandlerMethod（该做法在 Spring 5.3+ PathPatternParser 下会抛异常导致注解模式失效）。</p>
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
            ObjectProvider<ApiCryptoNonceStore> nonceStore) {
        return new ApiCryptoRequestBodyAdvice(resolver, objectMapper, properties, nonceStore);
    }

    @Bean
    @ConditionalOnMissingBean
    public ApiCryptoResponseBodyAdvice apiCryptoResponseBodyAdvice(
            ApiCryptoModeResolver resolver, ObjectMapper objectMapper, ApiCryptoProperties properties) {
        return new ApiCryptoResponseBodyAdvice(resolver, objectMapper, properties);
    }

    /** 兜底清理 ThreadLocal key：最高优先级进入、最后退出，保证任何路径都清理。 */
    @Bean
    public FilterRegistrationBean<ApiCryptoCleanupFilter> apiCryptoCleanupFilter() {
        FilterRegistrationBean<ApiCryptoCleanupFilter> registration =
                new FilterRegistrationBean<>(new ApiCryptoCleanupFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.addUrlPatterns("/*");
        registration.setName("apiCryptoCleanupFilter");
        return registration;
    }
}
