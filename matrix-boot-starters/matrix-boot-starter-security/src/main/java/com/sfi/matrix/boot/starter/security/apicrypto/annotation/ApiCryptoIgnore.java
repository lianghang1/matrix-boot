package com.sfi.matrix.boot.starter.security.apicrypto.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 加密豁免：标注的接口不走接口传输加解密（全程明文）。
 *
 * <p>global 模式下默认全加密，标本注解才豁免；annotation 模式下默认就不加密，
 * 本注解通常不需要标。判定优先级最高——同时标了 {@link ApiCrypto} 与
 * 本注解时，豁免生效。</p>
 *
 * @author lianghang
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiCryptoIgnore {
}
