package com.sfi.matrix.boot.common.apicrypto;

/**
 * 接口传输加密的请求级上下文：保存本次请求由客户端带来、服务端解出的对称密钥。
 *
 * <p>请求体解密后把对称 key 存入本上下文，响应体加密时复用同一把 key——
 * 客户端用自己生成时的那把 key 即可解密响应，无需服务端再传递密钥。</p>
 *
 * <p>生命周期严格绑定单个请求：Filter 在 finally 中调用 {@link #clear()}，
 * 避免线程池复用线程时把上一请求的密钥带给下一请求。异步 Servlet 场景
 * （请求与响应跨线程）不在支持范围，此类请求拿不到 key，响应不加密。</p>
 *
 * @author lianghang
 */
public final class ApiCryptoContext {

    private static final ThreadLocal<String> SYMMETRIC_KEY = new ThreadLocal<>();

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

    /** 清理（请求结束时必须调用）。 */
    public static void clear() {
        SYMMETRIC_KEY.remove();
    }
}
