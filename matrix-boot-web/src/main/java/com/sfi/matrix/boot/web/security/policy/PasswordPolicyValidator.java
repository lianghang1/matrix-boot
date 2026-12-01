package com.sfi.matrix.boot.web.security.policy;

import com.sfi.matrix.boot.core.exception.BizException;
import com.sfi.matrix.boot.core.exception.GlobalErrorCode;
import com.sfi.matrix.boot.web.security.config.SecurityProperties;

/**
 * 密码强度校验器，创建账号与修改密码时调用。
 *
 * <p>规则为最小长度 + 必须同时包含字母和数字，阈值经
 * {@code matrix-boot.security.password-policy} 可调——策略配置化，不写死在业务里。</p>
 *
 * @author lianghang
 */
public class PasswordPolicyValidator {

    private final SecurityProperties.PasswordPolicy policy;

    public PasswordPolicyValidator(SecurityProperties.PasswordPolicy policy) {
        this.policy = policy;
    }

    /** 校验不通过抛 BizException（code=400），通过则静默返回 */
    public void validate(String rawPassword) {
        if (rawPassword == null || rawPassword.length() < policy.getMinLength()) {
            throw BizException.of(GlobalErrorCode.BAD_REQUEST,
                    "密码长度至少 " + policy.getMinLength() + " 位");
        }
        if (policy.isRequireLetterAndDigit()) {
            boolean hasLetter = false;
            boolean hasDigit = false;
            for (char c : rawPassword.toCharArray()) {
                if (Character.isLetter(c)) {
                    hasLetter = true;
                }
                if (Character.isDigit(c)) {
                    hasDigit = true;
                }
            }
            if (!hasLetter || !hasDigit) {
                throw BizException.of(GlobalErrorCode.BAD_REQUEST, "密码必须同时包含字母和数字");
            }
        }
    }
}
