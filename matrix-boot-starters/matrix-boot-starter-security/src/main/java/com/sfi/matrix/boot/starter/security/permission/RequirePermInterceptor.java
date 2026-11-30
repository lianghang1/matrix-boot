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
 *   <li>方法级 {@code @RequirePerm} 优先——覆盖一切，用于自定义端点；</li>
 *   <li>端点方法带 {@link CrudPermSlot} 时，按槽位从类级 {@link CrudPerm} 取码（显式映射，
 *       继承方法同样生效），实现 CRUD 读写分离；</li>
 *   <li>类级 {@code @RequirePerm}（非 CRUD 的普通 controller）；</li>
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

        // 1) 方法级 @RequirePerm 优先——覆盖一切，用于自定义端点
        RequirePerm ann = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), RequirePerm.class);
        if (ann != null && ann.value().length > 0) {
            decide(ann);
            return true;
        }

        // 2) CRUD 端点：方法上的 @CrudPermSlot 决定槽位，从类级 @CrudPerm 取对应码。
        //    槽位标在基类端点上，findMergedAnnotation 沿继承方法链查找，子类重写仍生效。
        CrudPermSlot slot = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), CrudPermSlot.class);
        if (slot != null) {
            CrudPerm crud = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), CrudPerm.class);
            if (crud != null) {
                String code = codeOf(crud, slot.value());
                if (code != null && !code.isEmpty()) {
                    permissionChecker.require(code);
                }
                return true;
            }
        }

        // 3) 类级 @RequirePerm（非 CRUD 的普通 controller），从 bean 类型取
        ann = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), RequirePerm.class);
        if (ann != null && ann.value().length > 0) {
            decide(ann);
        }
        return true;
    }

    /** 按槽位从 {@link CrudPerm} 取权限码——显式映射，不依赖方法名。 */
    private static String codeOf(CrudPerm crud, CrudSlot slot) {
        switch (slot) {
            case LIST:
                return crud.list();
            case GET:
                return crud.get();
            case SAVE:
                return crud.save();
            case DELETE:
                return crud.delete();
            default:
                return null;
        }
    }

    private void decide(RequirePerm ann) {
        if (ann.mode() == RequirePerm.Mode.ALL) {
            permissionChecker.requireAll(ann.value());
        } else {
            permissionChecker.require(ann.value());
        }
    }
}
