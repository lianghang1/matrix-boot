package com.sfi.matrix.boot.common.desensitize.handler;

import com.sfi.matrix.boot.common.desensitize.annotation.BankCardDesensitize;
import com.sfi.matrix.boot.common.util.DesensitizeUtils;

/** 银行卡号脱敏处理器，规则委托 {@link DesensitizeUtils#bankCard(String)}。 */
public class BankCardDesensitizeHandler implements DesensitizationHandler<BankCardDesensitize> {

    @Override
    public String desensitize(String origin, BankCardDesensitize annotation) {
        return DesensitizeUtils.bankCard(origin);
    }
}
