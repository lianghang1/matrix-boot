package com.sfi.matrix.boot.common.accesslog;

/**
 * 访问日志的身份快照：框架层与认证体系之间的解耦桥梁。
 *
 * <p>访问日志在 starter-web，认证身份（LoginContext/LoginUser）在 starter-security，
 * 二者不能互相依赖。约定认证成功后，由认证侧把本快照写入 request attribute
 * （key 见 {@link AccessLogAttributes#IDENTITY}）；访问日志 Filter 在请求结束时
 * 从 request attribute 读取。用 request attribute 而非 ThreadLocal，是因为访问日志
 * Filter 位于 Security 链外层，后置执行时认证上下文已被清理，而 request attribute
 * 与请求同生命周期、稳定可读。</p>
 *
 * @author lianghang
 */
public class AccessIdentity {

    private final Long userId;
    private final String username;
    private final String userType;
    private final String tenantId;
    private final String deviceId;

    public AccessIdentity(Long userId, String username, String userType, String tenantId, String deviceId) {
        this.userId = userId;
        this.username = username;
        this.userType = userType;
        this.tenantId = tenantId;
        this.deviceId = deviceId;
    }

    public Long getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }

    public String getUserType() {
        return userType;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getDeviceId() {
        return deviceId;
    }
}
