package com.sfi.matrix.boot.starter.security.apicrypto.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 强制加密：标注的接口走接口传输加解密（请求体解密、响应 data 加密）。
 *
 * <p>annotation 模式下默认不加密，标本注解才加密；global 模式下默认全加密，
 * 本注解同样表示加密（此时通常不需要标）。可放 Controller 类或方法上，
 * 方法级优先于类级。</p>
 *
 * <p>报文协议与算法见 {@code matrix-boot.api-crypto} 配置；客户端按外层信封
 * {@code {encKey, data}} 构造请求，响应用同一把对称 key 解密。</p>
 *
 * @author lianghang
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiCrypto {
}
