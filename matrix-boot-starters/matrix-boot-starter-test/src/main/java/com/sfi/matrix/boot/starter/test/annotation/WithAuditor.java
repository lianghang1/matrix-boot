package com.sfi.matrix.boot.starter.test.annotation;

import com.sfi.matrix.boot.starter.test.extension.AuditorExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 为测试注入登录身份（审计人）：测试方法执行期间把指定账户装入 core 的
 * {@code LoginContext}，结束后自动清理，用于断言 createBy/updateBy。
 *
 * <p>审计人列存的是登录账户 accountId 的字符串形式，故注解收 long。
 * 支持类级与方法级，方法级优先。</p>
 *
 * @author lianghang
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@ExtendWith(AuditorExtension.class)
public @interface WithAuditor {

    /** 注入的登录账户 ID，默认 1。 */
    long value() default 1L;
}
