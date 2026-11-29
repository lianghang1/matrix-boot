package com.sfi.matrix.boot.common.desensitize.annotation;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.sfi.matrix.boot.common.desensitize.handler.ChineseNameDesensitizeHandler;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 中文姓名脱敏：{@code 张****}。 */
@Documented
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@DesensitizeBy(handler = ChineseNameDesensitizeHandler.class)
public @interface ChineseNameDesensitize {

    /** 禁用脱敏的 SpEL 表达式，为空则始终脱敏。 */
    String disable() default "";
}
