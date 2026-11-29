package com.sfi.matrix.boot.common.desensitize.handler;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

/**
 * 脱敏处理器接口。
 *
 * <p>对齐芋道 ruoyi-vue-pro 的 {@code DesensitizationHandler}：一个处理器对应一种脱敏规则；
 * 注解只负责声明类型和参数，规则集中在这里，输出与写入两侧共用。</p>
 *
 * @author lianghang
 */
public interface DesensitizationHandler<A extends Annotation> {

    /** 对原始值脱敏。入参 origin 为原始值，返回脱敏结果。 */
    String desensitize(String origin, A annotation);

    /**
     * 禁用脱敏的 SpEL 表达式，求值结果为 true 时跳过脱敏（阶段 3 接入权限）。
     * 约定注解上有 {@code disable()} 属性；没有则返回空串（不禁用）。
     */
    default String getDisable(A annotation) {
        try {
            Method method = annotation.annotationType().getMethod("disable");
            method.setAccessible(true);
            Object value = method.invoke(annotation);
            return value == null ? "" : value.toString();
        } catch (Exception ex) {
            return "";
        }
    }
}
