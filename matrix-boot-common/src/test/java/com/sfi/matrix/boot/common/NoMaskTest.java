package com.sfi.matrix.boot.common;

import com.sfi.matrix.boot.common.validation.NoMask;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.validation.ConstraintValidatorContext;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @NoMask 校验器测试：明文放行、掩码拒收、null 放行。
 *
 * @author lianghang
 */
class NoMaskTest {

    private final NoMask.Validator validator = new NoMask.Validator();
    private final ConstraintValidatorContext context = Mockito.mock(ConstraintValidatorContext.class);

    @Test
    void acceptsPlainValues() {
        assertTrue(validator.isValid("13812345678", context));
        assertTrue(validator.isValid("alice@example.com", context));
        assertTrue(validator.isValid("张三", context));
    }

    @Test
    void rejectsMaskedValues() {
        assertFalse(validator.isValid("138****5678", context));
        assertFalse(validator.isValid("a****@example.com", context));
        assertFalse(validator.isValid("110101****1234", context));
    }

    @Test
    void acceptsNullAndEmpty() {
        assertTrue(validator.isValid(null, context));
        assertTrue(validator.isValid("", context));
    }
}
