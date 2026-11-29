package com.sfi.matrix.boot.common.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作审计标记：标注在需要落库审计的 controller 方法上（opt-in，不全局拦截）。
 *
 * <p>注解本身是纯标记（无 Spring 依赖），放 common 供所有业务模块共用；
 * 落库切面由业务侧（iam）实现——切面写业务审计表，留在业务模块。</p>
 *
 * @author lianghang
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OperateLog {

    /** 模块名，如"用户管理" */
    String module() default "";

    /** 操作名，如"新增用户" */
    String operation() default "";
}
