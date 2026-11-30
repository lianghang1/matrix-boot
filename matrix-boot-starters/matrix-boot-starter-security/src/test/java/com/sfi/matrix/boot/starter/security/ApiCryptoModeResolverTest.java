package com.sfi.matrix.boot.starter.security;

import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.starter.security.apicrypto.annotation.ApiCrypto;
import com.sfi.matrix.boot.starter.security.apicrypto.annotation.ApiCryptoIgnore;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 加解密判定器单测：annotation/global 双模式、@ApiCryptoIgnore 豁免优先、
 * 类级注解、路径排除、非 JSON 转换器排除。
 *
 * @author lianghang
 */
class ApiCryptoModeResolverTest {

    @RequestMapping("/api/user")
    static class AnnotatedController {
        @ApiCrypto
        @PostMapping("/save")
        public String save(String body) {
            return body;
        }

        @PostMapping("/plain")
        public String plain(String body) {
            return body;
        }
    }

    @RequestMapping("/api/health")
    static class PlainController {
        @PostMapping("/check")
        public String check(String body) {
            return body;
        }
    }

    @ApiCrypto
    @RequestMapping("/api/classlevel")
    static class ClassLevelController {
        @PostMapping("/save")
        public String save(String body) {
            return body;
        }

        @ApiCryptoIgnore
        @PostMapping("/exempt")
        public String exempt(String body) {
            return body;
        }
    }

    @ApiCryptoIgnore
    @RequestMapping("/api/ignored")
    static class IgnoredClassController {
        @ApiCrypto
        @PostMapping("/conflict")
        public String conflict(String body) {
            return body;
        }
    }

    private ApiCryptoProperties props(ApiCryptoProperties.Mode mode, String... excludes) {
        ApiCryptoProperties p = new ApiCryptoProperties();
        p.setMode(mode);
        for (String e : excludes) {
            p.getExcludePaths().add(e);
        }
        return p;
    }

    private MethodParameter param(Class<?> controller, String method) throws NoSuchMethodException {
        Method m = controller.getMethod(method, String.class);
        return new MethodParameter(m, 0);
    }

    // ---------- annotation 模式 ----------

    @Test
    void annotationModeOnlyAnnotated() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(props(ApiCryptoProperties.Mode.ANNOTATION));
        assertTrue(resolver.shouldEncrypt(param(AnnotatedController.class, "save"),
                MappingJackson2HttpMessageConverter.class));
        assertFalse(resolver.shouldEncrypt(param(AnnotatedController.class, "plain"),
                MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void classLevelAnnotation() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(props(ApiCryptoProperties.Mode.ANNOTATION));
        assertTrue(resolver.shouldEncrypt(param(ClassLevelController.class, "save"),
                MappingJackson2HttpMessageConverter.class));
    }

    // ---------- global 模式 ----------

    @Test
    void globalModeEncryptsAll() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(props(ApiCryptoProperties.Mode.GLOBAL));
        assertTrue(resolver.shouldEncrypt(param(PlainController.class, "check"),
                MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void globalExcludePath() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(
                props(ApiCryptoProperties.Mode.GLOBAL, "/api/health/**"));
        assertFalse(resolver.shouldEncrypt(param(PlainController.class, "check"),
                MappingJackson2HttpMessageConverter.class));
    }

    // ---------- 豁免优先 ----------

    @Test
    void ignoreOverridesMethodAnnotation() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(props(ApiCryptoProperties.Mode.ANNOTATION));
        assertFalse(resolver.shouldEncrypt(param(ClassLevelController.class, "exempt"),
                MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void ignoreOnClassOverridesAnnotatedMethod() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(props(ApiCryptoProperties.Mode.ANNOTATION));
        assertFalse(resolver.shouldEncrypt(param(IgnoredClassController.class, "conflict"),
                MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void ignoreInGlobalMode() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(props(ApiCryptoProperties.Mode.GLOBAL));
        assertFalse(resolver.shouldEncrypt(param(ClassLevelController.class, "exempt"),
                MappingJackson2HttpMessageConverter.class));
    }

    // ---------- 非 JSON 转换器排除 ----------

    @Test
    void nonJsonConverterExcluded() throws Exception {
        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(props(ApiCryptoProperties.Mode.ANNOTATION));
        assertFalse(resolver.shouldEncrypt(param(AnnotatedController.class, "save"),
                StringHttpMessageConverter.class));
    }
}
