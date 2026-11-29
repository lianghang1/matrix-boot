package com.sfi.matrix.boot.starter.security.permission;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 方法级权限注解：声明访问该接口/类所需的权限标识（any-of / all-of）。
 *
 * <p>主流做法——URL 只做认证边界（SecurityFilterChain 的 anyRequest authenticated），
 * 业务授权用权限标识在方法上声明，与路由解耦。权限判断全局生效，与当前菜单/路由无关。</p>
 *
 * <p>用法：</p>
 * <pre>{@code
 * @RequirePerm("system:user:list")            // 单个权限
 * @RequirePerm({"system:user:list", "system:user:query"})  // 任一（默认 ANY）
 * @RequirePerm(value = {"a:b:c", "a:b:d"}, mode = Mode.ALL) // 全部满足
 * }</pre>
 *
 * <p>标注在类上时对类内所有 public 方法生效；方法上的标注覆盖类上的。
 * 与 {@link com.sfi.matrix.boot.starter.security.anonymous.Anonymous} 叠加时，
 * {@code @Anonymous} 优先（认证边界已 permitAll，无需授权）。</p>
 *
 * @author lianghang
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface RequirePerm {

    /** 权限标识，任一满足即通过（mode=ANY 时）。 */
    String[] value();

    /** 多权限的组合方式，默认任一满足。 */
    Mode mode() default Mode.ANY;

    enum Mode {
        /** 具备任一权限即通过 */
        ANY,
        /** 必须具备全部权限 */
        ALL
    }
}
