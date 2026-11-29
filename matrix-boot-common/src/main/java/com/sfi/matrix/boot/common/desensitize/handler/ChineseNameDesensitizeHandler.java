package com.sfi.matrix.boot.common.desensitize.handler;

import com.sfi.matrix.boot.common.desensitize.annotation.ChineseNameDesensitize;
import com.sfi.matrix.boot.common.util.DesensitizeUtils;

/** 中文姓名脱敏处理器，规则委托 {@link DesensitizeUtils#name(String)}。 */
public class ChineseNameDesensitizeHandler implements DesensitizationHandler<ChineseNameDesensitize> {

    @Override
    public String desensitize(String origin, ChineseNameDesensitize annotation) {
        return DesensitizeUtils.name(origin);
    }
}
