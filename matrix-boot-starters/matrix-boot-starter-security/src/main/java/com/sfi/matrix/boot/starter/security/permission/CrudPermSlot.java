package com.sfi.matrix.boot.starter.security.permission;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * CRUD 端点槽位标记：标在 {@code BaseCrudController} 的端点方法上，声明该端点属于哪个
 * {@link CrudSlot}。子类重写端点时无需重复标注——拦截器沿方法继承链查找该注解仍生效。
 *
 * <p>与子类类级 {@link CrudPerm} 配对使用：槽位决定取哪个属性，属性值是编译期常量权限码。</p>
 *
 * @author lianghang
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface CrudPermSlot {

    /** 该端点对应的槽位 */
    CrudSlot value();
}
