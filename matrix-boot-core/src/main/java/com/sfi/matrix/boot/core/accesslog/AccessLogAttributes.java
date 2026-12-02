package com.sfi.matrix.boot.core.accesslog;

/**
 * 访问日志在 request 作用域内的共享 key。
 *
 * <p>用 request attribute 作跨层桥接载体：认证侧（security）写入身份快照，
 * 异常侧（web 全局异常处理）写入系统异常，加解密侧（security）写入明文快照，
 * 访问日志 Filter（web）在 finally 统一读取。各方只依赖本类常量，互不产生编译期依赖。</p>
 *
 * @author lianghang
 */
public final class AccessLogAttributes {

    /** 身份快照，值为 {@link AccessIdentity}。 */
    public static final String IDENTITY = "matrix.accesslog.identity";

    /** 全局异常处理捕获的异常，值为 Throwable；供访问日志判定 success 与记录堆栈。 */
    public static final String SYSTEM_EXCEPTION = "matrix.accesslog.exception";

    /**
     * 解密后的明文请求体，值为 byte[]。ApiRequestAdvice 解密成功后写入；
     * 访问日志 Filter 优先读它，读不到再读自身 wrapper 缓存（未加密请求）。
     */
    public static final String PLAIN_REQUEST_BODY = "matrix.accesslog.plainRequestBody";

    /**
     * 加密前的明文响应体，值为 String。ApiResponseAdvice 加密前写入；
     * 访问日志 Filter 优先读它，读不到再读自身 wrapper 缓存（未加密响应）。
     */
    public static final String PLAIN_RESPONSE_BODY = "matrix.accesslog.plainResponseBody";

    private AccessLogAttributes() {
    }
}
