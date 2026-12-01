package com.sfi.matrix.boot.starter.security.apicrypto.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.common.accesslog.AccessLogRecorder;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.constant.FilterOrder;
import com.sfi.matrix.boot.starter.security.apicrypto.filter.ApiCryptoFilter;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoNonceStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 接口传输加解密的 Filter 层装配：判定器、加解密 Filter、nonce 去重。
 *
 * <p>仅在 {@code matrix-boot.api-crypto.enabled=true} 时生效。算法能力来自 starter-crypto
 * 的 {@code CryptoUtils}（静态工具），本模块只在 HTTP Filter 边界挂载加解密链路。</p>
 *
 * <p>加解密放在 Filter（而非 Advice）是为了让统一访问日志 AccessLogFilter 能读到明文：
 * order 锁为 {@link FilterOrder#API_CRYPTO}，排在 ACCESS_LOG 之前。</p>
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
    public FilterRegistrationBean<ApiCryptoFilter> apiCryptoFilterRegistration(
            ApiCryptoModeResolver resolver, ObjectMapper objectMapper,
            ApiCryptoProperties properties,
            ObjectProvider<ApiCryptoNonceStore> nonceStore,
            ObjectProvider<RequestMappingHandlerMapping> handlerMapping,
            ObjectProvider<AccessLogRecorder> recorderProvider) {
        ApiCryptoFilter filter = new ApiCryptoFilter(resolver, objectMapper, properties,
                nonceStore.getIfAvailable(), handlerMapping.getIfAvailable(), recorderProvider);
        FilterRegistrationBean<ApiCryptoFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(FilterOrder.API_CRYPTO);
        registration.addUrlPatterns("/*");
        registration.setName("apiCryptoFilter");
        return registration;
    }
}
