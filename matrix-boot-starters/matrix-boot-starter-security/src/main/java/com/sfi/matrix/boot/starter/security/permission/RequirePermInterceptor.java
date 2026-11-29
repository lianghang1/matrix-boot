package com.sfi.matrix.boot.starter.security.permission;

import com.sfi.matrix.boot.starter.security.anonymous.Anonymous;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * {@link RequirePerm} 方法级授权拦截器：在 MVC 层读取 handler 方法/类上的权限标识裁决。
 *
 * <p>与 {@link UrlPermissionInterceptor} 同属 MVC 拦截器体系，不引入 AOP，
 * 避免全局 CGLIB 代理带来的兼容问题；且只对 HTTP 接口生效，语义聚焦。</p>
 *
 * <p>裁决顺序：</p>
 * <ol>
 *   <li>非 HandlerMethod（静态资源等）放行；</li>
 *   <li>{@code @Anonymous} 标记的方法/类短路放行（认证边界已 permitAll）；</li>
 *   <li>方法级 {@code @RequirePerm} 优先，其次类级（controller 子类，含继承方法）；</li>
 *   <li>无注解放行；有注解按 ANY/ALL 调 {@link PermissionChecker} 裁决，无权抛 403。</li>
 * </ol>
 *
 * @author lianghang
 */
public class RequirePermInterceptor implements HandlerInterceptor {

    private final PermissionChecker permissionChecker;

    public RequirePermInterceptor(PermissionChecker permissionChecker) {
        this.permissionChecker = permissionChecker;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        HandlerMethod hm = (HandlerMethod) handler;

        // @Anonymous 优先：认证边界已放行，无需授权
        if (AnnotatedElementUtils.hasAnnotation(hm.getMethod(), Anonymous.class)
                || AnnotatedElementUtils.hasAnnotation(hm.getBeanType(), Anonymous.class)) {
            return true;
        }

        // 方法级覆盖类级；类级从 bean 类型取（controller 子类），对继承方法同样有效
        RequirePerm ann = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), RequirePerm.class);
        if (ann == null) {
            ann = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), RequirePerm.class);
        }
        if (ann == null || ann.value().length == 0) {
            return true;
        }

        if (ann.mode() == RequirePerm.Mode.ALL) {
            permissionChecker.requireAll(ann.value());
        } else {
            permissionChecker.require(ann.value());
        }
        return true;
    }
}
