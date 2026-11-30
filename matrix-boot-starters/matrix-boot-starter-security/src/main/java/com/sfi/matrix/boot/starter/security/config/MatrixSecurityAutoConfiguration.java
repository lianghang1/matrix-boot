package com.sfi.matrix.boot.starter.security.config;

import com.sfi.matrix.boot.common.exception.GlobalErrorCode;
import com.sfi.matrix.boot.common.result.R;
import com.sfi.matrix.boot.common.util.ServletUtils;
import com.sfi.matrix.boot.starter.security.anonymous.AnonymousScanner;
import com.sfi.matrix.boot.starter.security.permission.PermissionChecker;
import com.sfi.matrix.boot.starter.security.permission.RequirePermInterceptor;
import com.sfi.matrix.boot.starter.security.permission.UrlPermissionInterceptor;
import com.sfi.matrix.boot.starter.security.permission.UrlPermissionProvider;
import com.sfi.matrix.boot.starter.security.security.MatrixSecurityCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 安全边界自动装配：单条 SecurityFilterChain。
 *
 * <p>放行清单只认两类来源（意图跟代码走）：① {@code @Anonymous} 注解接口，
 * ② yml {@code matrix-boot.security.permit-urls} 兜底代码外路径；随后依次应用
 * {@link MatrixSecurityCustomizer} 扩展点（认证组件与项目规则在此挂载），
 * 最后 {@code anyRequest().authenticated()} 兜底——框架只管边界，默认全关。</p>
 *
 * <p>401/403 统一返回 JSON（带 traceId），无登录页重定向。</p>
 *
 * @author lianghang
 */
@Configuration
@EnableWebSecurity
// 不用 Spring Security 原生 @PreAuthorize：方法级授权统一走 @RequirePerm 自定义切面，
// 避免 GlobalMethodSecurity 的 CGLIB 代理（其 ObjectPostProcessor 为 final，高版本 JDK 下无法代理）
@EnableConfigurationProperties(SecurityProperties.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class MatrixSecurityAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(PasswordEncoder.class)
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain matrixSecurityChain(HttpSecurity http,
                                                     SecurityProperties properties,
                                                     ObjectProvider<RequestMappingHandlerMapping> handlerMapping,
                                                     ObjectProvider<MatrixSecurityCustomizer> customizers) throws Exception {
        http.csrf().disable()
                .sessionManagement().sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                .and()
                .authorizeRequests();
        if (handlerMapping.getIfAvailable() != null) {
            new AnonymousScanner(handlerMapping.getIfAvailable()).registerPermitAll(http);
        }
        if (!properties.getPermitUrls().isEmpty()) {
            http.authorizeRequests()
                    .antMatchers(properties.getPermitUrls().toArray(new String[0])).permitAll();
        }
        for (MatrixSecurityCustomizer customizer : customizers) {
            customizer.customize(http);
        }
        http.authorizeRequests().anyRequest().authenticated()
                .and()
                .exceptionHandling()
                .authenticationEntryPoint((request, response, e) ->
                        writeError(response, GlobalErrorCode.UNAUTHORIZED))
                .accessDeniedHandler((request, response, e) ->
                        writeError(response, GlobalErrorCode.FORBIDDEN));
        return http.build();
    }

    private static void writeError(javax.servlet.http.HttpServletResponse response,
                                   GlobalErrorCode errorCode) {
        response.setStatus(errorCode.getHttpStatus());
        ServletUtils.writeJSON(response, R.fail(errorCode));
    }

    @Bean
    public com.sfi.matrix.boot.starter.security.apiencrypt.ApiEncryptRequestBodyAdvice apiEncryptRequestBodyAdvice() {
        return new com.sfi.matrix.boot.starter.security.apiencrypt.ApiEncryptRequestBodyAdvice();
    }

    @Bean
    public com.sfi.matrix.boot.starter.security.apiencrypt.ApiEncryptResponseBodyAdvice apiEncryptResponseBodyAdvice(
            com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        return new com.sfi.matrix.boot.starter.security.apiencrypt.ApiEncryptResponseBodyAdvice(objectMapper);
    }

    /** 权限裁决器（编程式 has/require 与 URL 拦截器共用）。 */
    @Bean
    public PermissionChecker permissionChecker() {
        return new PermissionChecker();
    }

    /**
     * 方法级授权拦截器：@RequirePerm 权限标识裁决，与注解同模块内聚。
     * 与 UrlPermissionInterceptor 同属 MVC 拦截器体系，无需 AOP。
     */
    @Bean
    @ConditionalOnMissingBean(RequirePermInterceptor.class)
    public RequirePermInterceptor requirePermInterceptor(PermissionChecker permissionChecker) {
        return new RequirePermInterceptor(permissionChecker);
    }

    /**
     * URL 权限拦截器：认证之后按 URL + 方法匹配业务提供的规则做 any-of 校验。
     *
     * <p>{@link UrlPermissionProvider} 缺席时传 null，非严格模式下退化为「只认证不授权」，
     * 保证无菜单体系的项目仍可用。业务实现该 Bean 即接管 URL→权限映射。</p>
     *
     * <p>{@code matrix-boot.security.url-permission-strict=true} 时，未命中任何规则的 URL
     * 直接 403；{@code permit-urls} 与 {@code @Anonymous} 始终短路放行。</p>
     */
    @Bean
    @ConditionalOnMissingBean(UrlPermissionInterceptor.class)
    public UrlPermissionInterceptor urlPermissionInterceptor(
            PermissionChecker permissionChecker,
            SecurityProperties properties,
            ObjectProvider<UrlPermissionProvider> urlPermissionProvider) {
        return new UrlPermissionInterceptor(urlPermissionProvider.getIfAvailable(), permissionChecker,
                properties.isUrlPermissionStrict(), properties.getPermitUrls());
    }

    @Bean
    public WebMvcConfigurer permissionInterceptorsConfigurer(
            UrlPermissionInterceptor urlInterceptor, RequirePermInterceptor requirePermInterceptor,
            SecurityProperties properties) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                // 一个系统约定一种模式，启动期只挂对应的一套拦截器，两种授权不混用。
                // 用枚举判断而非 @ConditionalOnProperty：yml 写 code/CODE/Code 都能绑定，
                // 大小写无关； Bean 本身保持存在（无副作用），只是不入 MVC 处理链。
                if (properties.getPermissionMode() == SecurityProperties.PermissionMode.URL) {
                    registry.addInterceptor(urlInterceptor).addPathPatterns("/**");
                } else {
                    registry.addInterceptor(requirePermInterceptor).addPathPatterns("/**");
                }
            }
        };
    }
}
