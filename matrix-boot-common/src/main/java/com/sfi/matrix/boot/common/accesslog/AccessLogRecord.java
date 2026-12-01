package com.sfi.matrix.boot.common.accesslog;

import java.time.LocalDateTime;

/**
 * 一次 HTTP 请求的访问日志快照（框架采集产物，交给业务层落库）。
 *
 * <p>框架只负责在 Filter 层按统一口径采集 HTTP 事实与耗时，不关心存储；
 * 落库由业务仓实现 {@link AccessLogRecorder} 完成——这样 starter-web 不依赖任何
 * 业务实体，业务表结构由业务自己定义。</p>
 *
 * <p>入参、响应、异常堆栈在写入本对象前均已脱敏并截断，原文不进日志。</p>
 *
 * @author lianghang
 */
public class AccessLogRecord {

    private String traceId;
    private Long userId;
    private String username;
    /** 账号类型：OPERATOR / MEMBER / APP（匿名请求为 null）。 */
    private String userType;
    private String tenantId;
    private String requestMethod;
    private String requestUri;
    private String queryString;
    private String requestBody;
    private String clientIp;
    private String ipRegion;
    private String userAgent;
    private String browser;
    private String os;
    private String deviceId;
    private Integer httpStatus;
    /** 业务响应码（R.code）；非 R 响应或异常时为 null。 */
    private Integer resultCode;
    private String resultMsg;
    private Boolean success;
    private String errorMsg;
    private String errorStack;
    private String responseBody;
    private String module;
    private String operation;
    private LocalDateTime beginTime;
    private LocalDateTime endTime;
    private Long durationMs;
    /** 入参是否因超长/超限被截断（落库后可标注）。 */
    private Boolean requestBodyTruncated;
    /** 响应是否因超长被截断。 */
    private Boolean responseBodyTruncated;

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getUserType() {
        return userType;
    }

    public void setUserType(String userType) {
        this.userType = userType;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String getRequestMethod() {
        return requestMethod;
    }

    public void setRequestMethod(String requestMethod) {
        this.requestMethod = requestMethod;
    }

    public String getRequestUri() {
        return requestUri;
    }

    public void setRequestUri(String requestUri) {
        this.requestUri = requestUri;
    }

    public String getQueryString() {
        return queryString;
    }

    public void setQueryString(String queryString) {
        this.queryString = queryString;
    }

    public String getRequestBody() {
        return requestBody;
    }

    public void setRequestBody(String requestBody) {
        this.requestBody = requestBody;
    }

    public String getClientIp() {
        return clientIp;
    }

    public void setClientIp(String clientIp) {
        this.clientIp = clientIp;
    }

    public String getIpRegion() {
        return ipRegion;
    }

    public void setIpRegion(String ipRegion) {
        this.ipRegion = ipRegion;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getBrowser() {
        return browser;
    }

    public void setBrowser(String browser) {
        this.browser = browser;
    }

    public String getOs() {
        return os;
    }

    public void setOs(String os) {
        this.os = os;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    public void setHttpStatus(Integer httpStatus) {
        this.httpStatus = httpStatus;
    }

    public Integer getResultCode() {
        return resultCode;
    }

    public void setResultCode(Integer resultCode) {
        this.resultCode = resultCode;
    }

    public String getResultMsg() {
        return resultMsg;
    }

    public void setResultMsg(String resultMsg) {
        this.resultMsg = resultMsg;
    }

    public Boolean getSuccess() {
        return success;
    }

    public void setSuccess(Boolean success) {
        this.success = success;
    }

    public String getErrorMsg() {
        return errorMsg;
    }

    public void setErrorMsg(String errorMsg) {
        this.errorMsg = errorMsg;
    }

    public String getErrorStack() {
        return errorStack;
    }

    public void setErrorStack(String errorStack) {
        this.errorStack = errorStack;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public void setResponseBody(String responseBody) {
        this.responseBody = responseBody;
    }

    public String getModule() {
        return module;
    }

    public void setModule(String module) {
        this.module = module;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public LocalDateTime getBeginTime() {
        return beginTime;
    }

    public void setBeginTime(LocalDateTime beginTime) {
        this.beginTime = beginTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public Boolean getRequestBodyTruncated() {
        return requestBodyTruncated;
    }

    public void setRequestBodyTruncated(Boolean requestBodyTruncated) {
        this.requestBodyTruncated = requestBodyTruncated;
    }

    public Boolean getResponseBodyTruncated() {
        return responseBodyTruncated;
    }

    public void setResponseBodyTruncated(Boolean responseBodyTruncated) {
        this.responseBodyTruncated = responseBodyTruncated;
    }
}
