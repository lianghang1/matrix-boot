package com.sfi.matrix.boot.common.desensitize.handler;

import com.sfi.matrix.boot.common.desensitize.annotation.IdCardDesensitize;
import com.sfi.matrix.boot.common.util.DesensitizeUtils;

/** 身份证号脱敏处理器，规则委托 {@link DesensitizeUtils#idCard(String)}。 */
public class IdCardDesensitizeHandler implements DesensitizationHandler<IdCardDesensitize> {

    @Override
    public String desensitize(String origin, IdCardDesensitize annotation) {
        return DesensitizeUtils.idCard(origin);
    }
}
