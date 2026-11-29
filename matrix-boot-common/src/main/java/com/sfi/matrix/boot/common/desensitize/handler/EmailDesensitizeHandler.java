package com.sfi.matrix.boot.common.desensitize.handler;

import com.sfi.matrix.boot.common.desensitize.annotation.EmailDesensitize;
import com.sfi.matrix.boot.common.util.DesensitizeUtils;

/** 邮箱脱敏处理器，规则委托 {@link DesensitizeUtils#email(String)}。 */
public class EmailDesensitizeHandler implements DesensitizationHandler<EmailDesensitize> {

    @Override
    public String desensitize(String origin, EmailDesensitize annotation) {
        return DesensitizeUtils.email(origin);
    }
}
