package com.sfi.matrix.boot.common.accesslog;

/**
 * 访问日志落库扩展点：框架采集与业务存储之间的唯一契约。
 *
 * <p>starter-web 的 AccessLogFilter 只负责在 Filter 层采集 HTTP 事实并封装成
 * {@link AccessLogRecord}，不依赖任何业务实体或仓储；具体落到哪张表、用什么
 * ORM，由业务仓实现本接口并注册为 Bean。框架通过 SpringContextHolder 无侵入
 * 发现实现——缺席时访问日志仅保留纲要级文件日志，落库静默跳过。</p>
 *
 * <p>实现方约定：本方法在请求线程的 finally 中调用，实现内部必须自行异步化或
 * 保证轻量；任何落库异常都必须吞掉，绝不能影响业务主流程。</p>
 *
 * @author lianghang
 */
public interface AccessLogRecorder {

    /** 记录一条访问日志。实现必须保证不抛异常、不阻塞业务。 */
    void record(AccessLogRecord record);
}
