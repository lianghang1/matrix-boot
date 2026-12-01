package com.sfi.matrix.boot.web.apicrypto;

import com.alibaba.ttl.TransmittableThreadLocal;

/**
 * 接口传输加密的请求级上下文：保存本次请求由客户端带来、服务端解出的对称密钥。
 *
 * <p>请求体解密后把对称 key 存入本上下文，响应体加密时复用同一把 key——
 * 客户端用自己生成时的那把 key 即可解密响应，无需服务端再传递密钥。</p>
 *
 * <p>请求侧判定本请求需要加密时调用 {@link #markActive()} 打标；响应侧只依据
 * {@link #isActive()} 决定是否加密，不再重复判定。未打标的请求（GET / form /
 * 注解未命中）响应不加密，也不会因缺 key 报错。</p>
 *
 * <p>底座使用阿里 TransmittableThreadLocal，与登录身份等线程级上下文一致：
 * 经线程池或 {@code @Async} 提交的任务同样取得到提交那一刻的密钥与标记。</p>
 *
 * <p>生命周期严格绑定单个请求：Filter 在 finally 中调用 {@link #clear()}，
 * 避免线程池复用线程时把上一请求的密钥与标记带给下一请求。</p>
 *
 * @author lianghang
 */
public final class ApiCryptoContext {

    private static final TransmittableThreadLocal<String> SYMMETRIC_KEY = new TransmittableThreadLocal<>();
    private static final TransmittableThreadLocal<Boolean> ACTIVE = new TransmittableThreadLocal<>();

    private ApiCryptoContext() {
    }

    /** 保存本次请求的对称密钥明文。 */
    public static void setSymmetricKey(String key) {
        SYMMETRIC_KEY.set(key);
    }

    /** 读取本次请求的对称密钥明文；未设置返回 null。 */
    public static String getSymmetricKey() {
        return SYMMETRIC_KEY.get();
    }

    /** 本次请求是否存在可用的对称密钥。 */
    public static boolean hasSymmetricKey() {
        return SYMMETRIC_KEY.get() != null;
    }

    /** 请求侧判定本请求需要传输加密后打标。 */
    public static void markActive() {
        ACTIVE.set(Boolean.TRUE);
    }

    /** 本次请求是否已在请求侧判定要走传输加密。 */
    public static boolean isActive() {
        return Boolean.TRUE.equals(ACTIVE.get());
    }

    /** 清理（请求结束时必须调用，密钥与标记一并清除）。 */
    public static void clear() {
        SYMMETRIC_KEY.remove();
        ACTIVE.remove();
    }
}
