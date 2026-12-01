package com.sfi.matrix.boot.core.desensitize.handler;

import com.sfi.matrix.boot.core.desensitize.annotation.MobileDesensitize;
import com.sfi.matrix.boot.core.util.DesensitizeUtils;

/** 手机号脱敏处理器，规则委托 {@link DesensitizeUtils#phone(String)}。 */
public class MobileDesensitizeHandler implements DesensitizationHandler<MobileDesensitize> {

    @Override
    public String desensitize(String origin, MobileDesensitize annotation) {
        return DesensitizeUtils.phone(origin);
    }
}
