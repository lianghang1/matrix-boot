package com.sfi.matrix.boot.starter.security.config;

import com.sfi.matrix.boot.starter.security.config.SecurityProperties.PermissionMode;
import com.sfi.matrix.boot.starter.security.permission.PermissionChecker;
import com.sfi.matrix.boot.starter.security.permission.RequirePermInterceptor;
import com.sfi.matrix.boot.starter.security.permission.UrlPermissionInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 模式开关：一个系统只挂一套授权拦截器，两种模式互斥。
 *
 * @author lianghang
 */
class PermissionModeTest {

    private final PermissionChecker checker = new PermissionChecker();
    private final RequirePermInterceptor require = new RequirePermInterceptor(checker);
    private final UrlPermissionInterceptor url =
            new UrlPermissionInterceptor(null, checker, false, Collections.emptyList());

    private WebMvcConfigurer configurer(SecurityProperties props) {
        return new MatrixSecurityAutoConfiguration().permissionInterceptorsConfigurer(url, require, props);
    }

    @Test
    void defaultModeIsCode() {
        assertEquals(PermissionMode.CODE, new SecurityProperties().getPermissionMode());
    }

    @Test
    void defaultModeRegistersOnlyRequirePermInterceptor() throws Exception {
        List<Object> registered = registeredInterceptors(configurer(new SecurityProperties()));
        assertEquals(1, registered.size());
        assertSame(require, registered.get(0));
    }

    @Test
    void codeModeRegistersOnlyRequirePermInterceptor() throws Exception {
        SecurityProperties props = new SecurityProperties();
        props.setPermissionMode(PermissionMode.CODE);
        List<Object> registered = registeredInterceptors(configurer(props));
        assertEquals(1, registered.size());
        assertSame(require, registered.get(0));
    }

    @Test
    void urlModeRegistersOnlyUrlPermissionInterceptor() throws Exception {
        SecurityProperties props = new SecurityProperties();
        props.setPermissionMode(PermissionMode.URL);
        List<Object> registered = registeredInterceptors(configurer(props));
        assertEquals(1, registered.size());
        assertSame(url, registered.get(0));
    }

    /** 反射读取 InterceptorRegistry 实际注册的拦截器实例。 */
    @SuppressWarnings("unchecked")
    private static List<Object> registeredInterceptors(WebMvcConfigurer configurer) throws Exception {
        InterceptorRegistry registry = new InterceptorRegistry();
        configurer.addInterceptors(registry);

        Field regsField = InterceptorRegistry.class.getDeclaredField("registrations");
        regsField.setAccessible(true);
        List<InterceptorRegistration> regs = (List<InterceptorRegistration>) regsField.get(registry);

        Field interceptorField = InterceptorRegistration.class.getDeclaredField("interceptor");
        interceptorField.setAccessible(true);
        List<Object> result = new ArrayList<>();
        for (InterceptorRegistration reg : regs) {
            result.add(interceptorField.get(reg));
        }
        return result;
    }
}
