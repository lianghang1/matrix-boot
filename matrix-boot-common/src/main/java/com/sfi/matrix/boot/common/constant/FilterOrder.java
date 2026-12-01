package com.sfi.matrix.boot.common.constant;

import org.springframework.core.Ordered;

/**
 * 框架内置 Filter 顺序表：各 starter 注册 Filter 时统一引用，
 * 避免散落魔法数导致跨 starter 顺序漂移。业务 Filter 按需插在间隙。
 *
 * @author lianghang
 */
public final class FilterOrder {

    public static final int TRACE_ID = Ordered.HIGHEST_PRECEDENCE;
    public static final int XSS = Ordered.HIGHEST_PRECEDENCE + 10;
    /**
     * 接口传输加解密 Filter：请求解密发生在访问日志之前，响应加密发生在访问日志之后
     * ——AccessLog 夹在两者中间，读到的始终是明文。
     */
    public static final int API_CRYPTO = Ordered.HIGHEST_PRECEDENCE + 20;
    /** 访问日志采集：在解密之后、加密之前Sampler 明文快照。 */
    public static final int ACCESS_LOG = Ordered.HIGHEST_PRECEDENCE + 30;
    public static final int CORS = Ordered.HIGHEST_PRECEDENCE + 100;
    public static final int AUTHENTICATION = Ordered.HIGHEST_PRECEDENCE + 200;
    public static final int AUTHORIZATION = Ordered.HIGHEST_PRECEDENCE + 300;
    public static final int REPEAT_SUBMIT = Ordered.HIGHEST_PRECEDENCE + 400;

    private FilterOrder() {
    }
}
