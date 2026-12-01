package com.sfi.matrix.boot.web.response.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 响应包装豁免：标注的方法 / 类不走统一响应包装，直接返回原始返回值。
 *
 * <p>可放 Controller 类或方法上，方法级优先于类级。</p>
 *
 * @author lianghang
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiResponseIgnore {
}
