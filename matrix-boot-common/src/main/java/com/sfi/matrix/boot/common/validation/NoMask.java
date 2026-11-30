package com.sfi.matrix.boot.common.validation;

import com.sfi.matrix.boot.common.util.DesensitizeUtils;

import javax.validation.Constraint;
import javax.validation.ConstraintValidator;
import javax.validation.ConstraintValidatorContext;
import javax.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 防脱敏值回填：被标注字段不得含掩码（{@code ****}），命中即校验失败。
 *
 * <p>场景：脱敏后的手机号 {@code 138****5678} 被前端回填提交，若不拦截会覆盖库中明文、
 * 永久丢失且不可恢复。本注解标在入参 DTO 的敏感字段上，配合 {@code @Valid} 生效。
 * 与 {@code DesensitizeUtils.MASK} 共用掩码特征，不另造匹配规则。</p>
 *
 * <p>null / 空串放行（由 {@code @NotBlank} 等按需约束）；只做掩码特征检测，
 * 不对合法含星号的非敏感值生效——只标在明确敏感字段上即可。</p>
 *
 * <pre>
 * public class UserRequest {
 *     &#64;NoMask(message = "手机号不能是脱敏后的值")
 *     private String mobile;
 * }
 * </pre>
 *
 * @author lianghang
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = NoMask.Validator.class)
public @interface NoMask {

    String message() default "不能提交脱敏后的值，请提供完整信息";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** 校验器：复用 DesensitizeUtils.isMasked 的掩码判定。 */
    class Validator implements ConstraintValidator<NoMask, CharSequence> {

        @Override
        public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
            return !DesensitizeUtils.isMasked(value == null ? null : value.toString());
        }
    }
}
