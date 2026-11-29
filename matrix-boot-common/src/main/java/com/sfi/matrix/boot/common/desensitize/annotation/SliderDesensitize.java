package com.sfi.matrix.boot.common.desensitize.annotation;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.sfi.matrix.boot.common.desensitize.handler.SliderDesensitizeHandler;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 通用滑块脱敏：保留前 prefixKeep 位、后 suffixKeep 位，中间打码（地址等场景）。 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@DesensitizeBy(handler = SliderDesensitizeHandler.class)
public @interface SliderDesensitize {

    /** 保留的前缀位数。 */
    int prefixKeep() default 2;

    /** 保留的后缀位数。 */
    int suffixKeep() default 2;

    /** 禁用脱敏的 SpEL 表达式，为空则始终脱敏。 */
    String disable() default "";
}
