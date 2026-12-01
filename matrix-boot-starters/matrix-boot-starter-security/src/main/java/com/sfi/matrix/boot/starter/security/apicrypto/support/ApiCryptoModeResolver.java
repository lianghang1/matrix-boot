package com.sfi.matrix.boot.starter.security.apicrypto.support;

import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.starter.security.apicrypto.annotation.ApiCrypto;
import com.sfi.matrix.boot.starter.security.apicrypto.annotation.ApiCryptoIgnore;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 接口加解密判定器：一个方法决定是否对当前端点做传输加解密。
 *
 * <p>裁决顺序（与权限体系同风格）：
 * <ol>
 *   <li>非 application/json 转换器 -> 不加密（multipart/form-data、文件、SSE 等绕过）；</li>
 *   <li>{@code @ApiCryptoIgnore}（方法/类）-> 不加密，优先级最高；</li>
 *   <li>{@code @ApiCrypto}（方法/类）-> 加密；</li>
 *   <li>global 模式且路径未命中 excludePaths -> 加密；</li>
 *   <li>其余 -> 不加密。</li>
 * </ol>
 *
 * <p>注解沿继承链查找（{@code findMergedAnnotation}），子类重写父类方法仍生效；
 * 方法级优先于类级，与 {@code @RequirePerm} 的行为一致。</p>
 *
 * @author lianghang
 */
public class ApiCryptoModeResolver {

    private final ApiCryptoProperties properties;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public ApiCryptoModeResolver(ApiCryptoProperties properties) {
        this.properties = properties;
    }

    /** RequestBodyAdvice 侧判定：带转换器类型，用于排除非 JSON。 */
    public boolean shouldEncrypt(MethodParameter parameter,
                                 Class<? extends HttpMessageConverter<?>> converterType) {
        if (!isJsonConverter(converterType)) {
            return false;
        }
        return shouldEncrypt(parameter);
    }

    /** 通用判定：仅看注解与模式（响应侧用）。 */
    public boolean shouldEncrypt(MethodParameter parameter) {
        // 1) @ApiCryptoIgnore 优先（方法 -> 类）
        if (AnnotatedElementUtils.hasAnnotation(parameter.getMethod(), ApiCryptoIgnore.class)
                || AnnotatedElementUtils.hasAnnotation(parameter.getContainingClass(), ApiCryptoIgnore.class)) {
            return false;
        }
        // 2) @ApiCrypto（方法 -> 类）
        if (AnnotatedElementUtils.hasAnnotation(parameter.getMethod(), ApiCrypto.class)
                || AnnotatedElementUtils.hasAnnotation(parameter.getContainingClass(), ApiCrypto.class)) {
            return true;
        }
        // 3) global 模式：默认加密，路径豁免清单排除
        if (properties.getMode() == ApiCryptoProperties.Mode.GLOBAL) {
            return !isExcludedPath(parameter);
        }
        // 4) annotation 模式默认不加密
        return false;
    }

    /** global 模式下的路径排除：从方法上的 @RequestMapping 拼出完整路径再匹配。 */
    private boolean isExcludedPath(MethodParameter parameter) {
        List<String> excludePaths = properties.getExcludePaths();
        if (excludePaths.isEmpty()) {
            return false;
        }
        String path = RequestMappingPathResolver.resolve(parameter);
        if (path == null) {
            return false;
        }
        for (String pattern : excludePaths) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private boolean isJsonConverter(Class<? extends HttpMessageConverter<?>> converterType) {
        if (converterType == null) {
            return true;
        }
        String name = converterType.getName();
        // Jackson / Gson 的 JSON 转换器；String、ByteArray、FormHttpMessageConverter 等一律排除
        return name.contains("MappingJackson2HttpMessageConverter")
                || name.contains("GsonHttpMessageConverter")
                || name.contains("JsonHttpMessageConverter");
    }

    /**
     * Filter 阶段判定（拿不到 MethodParameter，改由 HandlerMethod + 请求 URI 裁决）。
     *
     * <p>裁决顺序与 {@link #shouldEncrypt(MethodParameter)} 完全一致：
     * @ApiCryptoIgnore > @ApiCrypto > global 模式（按 requestURI 排除）> 不加密。
     * 非 HandlerMethod（静态资源等）在 global 模式下按路径判定，注解模式下不加密。</p>
     *
     * @param handlerMethod 匹配到的处理器方法；可能为 null
     * @param requestUri    当前请求 URI（global 模式路径排除用）
     */
    public boolean shouldEncrypt(HandlerMethod handlerMethod, String requestUri) {
        if (handlerMethod != null) {
            Method method = handlerMethod.getMethod();
            Class<?> beanType = handlerMethod.getBeanType();
            // 1) @ApiCryptoIgnore 优先
            if (AnnotatedElementUtils.hasAnnotation(method, ApiCryptoIgnore.class)
                    || AnnotatedElementUtils.hasAnnotation(beanType, ApiCryptoIgnore.class)) {
                return false;
            }
            // 2) @ApiCrypto
            if (AnnotatedElementUtils.hasAnnotation(method, ApiCrypto.class)
                    || AnnotatedElementUtils.hasAnnotation(beanType, ApiCrypto.class)) {
                return true;
            }
        }
        // 3) global 模式：按实际请求 URI 匹配排除清单
        if (properties.getMode() == ApiCryptoProperties.Mode.GLOBAL) {
            return !isExcludedUri(requestUri);
        }
        // 4) annotation 模式默认不加密
        return false;
    }

    /** global 模式路径排除：直接用 requestURI 匹配，比拼 @RequestMapping 更准（含前缀）。 */
    private boolean isExcludedUri(String requestUri) {
        List<String> excludePaths = properties.getExcludePaths();
        if (requestUri == null || excludePaths.isEmpty()) {
            return false;
        }
        for (String pattern : excludePaths) {
            if (pathMatcher.match(pattern, requestUri)) {
                return true;
            }
        }
        return false;
    }
}
