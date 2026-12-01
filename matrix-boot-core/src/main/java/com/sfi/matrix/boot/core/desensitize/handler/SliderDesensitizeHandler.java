package com.sfi.matrix.boot.core.desensitize.handler;

import com.sfi.matrix.boot.core.desensitize.annotation.SliderDesensitize;
import com.sfi.matrix.boot.core.util.DesensitizeUtils;

/** 通用滑块脱敏处理器，规则委托 {@link DesensitizeUtils#custom(String, int, int)}。 */
public class SliderDesensitizeHandler implements DesensitizationHandler<SliderDesensitize> {

    @Override
    public String desensitize(String origin, SliderDesensitize annotation) {
        return DesensitizeUtils.custom(origin, annotation.prefixKeep(), annotation.suffixKeep());
    }
}
