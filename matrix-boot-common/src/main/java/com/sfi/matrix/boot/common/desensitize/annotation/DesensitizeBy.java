package com.sfi.matrix.boot.common.desensitize.annotation;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.sfi.matrix.boot.common.desensitize.handler.DesensitizationHandler;
import com.sfi.matrix.boot.common.desensitize.serializer.StringDesensitizeSerializer;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 脱敏元注解：使用方自定义脱敏注解时，用本注解声明其处理器。
 *
 * <p>对齐芋道 ruoyi-vue-pro 的 {@code @DesensitizeBy}：注解只声明"用哪个处理器"，
 * 规则逻辑写在处理器里，输出（Jackson 序列化）、编程式脱敏、写入守护共用同一份处理器。</p>
 *
 * <pre>
 * &#64;Documented
 * &#64;Target(ElementType.FIELD)
 * &#64;Retention(RetentionPolicy.RUNTIME)
 * &#64;JacksonAnnotationsInside
 * &#64;DesensitizeBy(handler = MobileDesensitizeHandler.class)
 * public @interface MobileDesensitize {
 *     String disable() default "";
 * }
 * </pre>
 *
 * @author lianghang
 */
@Documented
@Target(ElementType.ANNOTATION_TYPE)
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@JsonSerialize(using = StringDesensitizeSerializer.class)
public @interface DesensitizeBy {

    /** 脱敏处理器，必须实现 {@link DesensitizationHandler}。 */
    @SuppressWarnings("rawtypes")
    Class<? extends DesensitizationHandler> handler();
}
