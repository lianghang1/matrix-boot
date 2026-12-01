package com.sfi.matrix.boot.common.accesslog;

/**
 * 访问日志在 request 作用域内的共享 key。
 *
 * <p>用 request attribute 作跨层桥接载体：认证侧（security）写入身份快照，
 * 异常侧（web 全局异常处理）写入系统异常，访问日志 Filter（web）在 finally 统一读取。
 * 三者只依赖本类常量，互不产生编译期依赖。</p>
 *
 * @author lianghang
 */
public final class AccessLogAttributes {

    /** 身份快照，值为 {@link AccessIdentity}。 */
    public static final String IDENTITY = "matrix.accesslog.identity";

    /** 全局异常处理捕获的异常，值为 Throwable；供访问日志判定 success 与记录堆栈。 */
    public static final String SYSTEM_EXCEPTION = "matrix.accesslog.exception";

    /** 响应体序列化后的明文快照（供加密前的访问日志读取），值为 String。 */
    public static final String RESPONSE_BODY = "matrix.accesslog.responseBody";

    private AccessLogAttributes() {
    }
}
