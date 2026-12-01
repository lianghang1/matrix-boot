package com.sfi.matrix.boot.starter.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * starter-web 配置属性，绑定前缀 {@code matrix-boot.web}。
 *
 * <p>仅承载行为开关与白名单类配置：访问日志开关、XSS 过滤开关与排除路径、
 * CORS 白名单。CORS 刻意设计为默认关闭——未显式配置来源即不放开跨域。</p>
 *
 * @author lianghang
 */
@ConfigurationProperties(prefix = "matrix-boot.web")
public class WebProperties {

    private Cors cors = new Cors();

    /** 访问日志切面开关（END 行）。 */
    private boolean accessLogEnabled = true;

    /**
     * 访问日志 START 行开关：进入请求时在 TraceIdFilter 记录到达性证明，
     * 与 END 行靠 traceId 配对；有 START 无 END 即请求中断信号。默认开启。
     */
    private boolean accessLogStartLine = true;

    /**
     * 统一访问日志 Filter 开关（落库一条完整记录，作为主访问日志载体）。
     * 默认开启；关闭后仅保留 TraceIdFilter START 行与 AccessLogAspect 文件 END 行。
     */
    private boolean accessLogFilterEnabled = true;

    /** 是否采集入参/响应 body 快照（脱敏+截断）。关闭后仅记访问事实，性能最优。 */
    private boolean accessLogRecordBody = true;

    /** 访问日志排除路径（Ant 风格），如 /actuator/**。 */
    private java.util.List<String> accessLogExcludeUrls = new ArrayList<>();

    /** IP 归属地库（ip2region.xdb 约 11MB）启动加载开关，关闭后 getRegion 返回空串。 */
    private boolean ipRegionEnabled = true;

    /** XSS 过滤（默认开启，参数与 body 尖括号转义）。 */
    private Xss xss = new Xss();

    public static class Xss {

        /** 是否启用 XSS 过滤。 */
        private boolean enabled = true;

        /** 排除路径（Ant 风格，如富文本编辑接口 /internal/rich/**）。 */
        private List<String> excludeUrls = new ArrayList<>();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public List<String> getExcludeUrls() {
            return excludeUrls;
        }

        public void setExcludeUrls(List<String> excludeUrls) {
            this.excludeUrls = excludeUrls;
        }
    }

    public static class Cors {

        /** 允许的跨域来源；为空表示不启用 CORS 配置（默认关闭，禁止全放开）。 */
        private List<String> allowedOrigins = new ArrayList<>();

        private List<String> allowedMethods = new ArrayList<>();

        private List<String> allowedHeaders = new ArrayList<>();

        /** 预检请求缓存时间（秒）。 */
        private long maxAge = 1800;

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }

        public List<String> getAllowedMethods() {
            return allowedMethods;
        }

        public void setAllowedMethods(List<String> allowedMethods) {
            this.allowedMethods = allowedMethods;
        }

        public List<String> getAllowedHeaders() {
            return allowedHeaders;
        }

        public void setAllowedHeaders(List<String> allowedHeaders) {
            this.allowedHeaders = allowedHeaders;
        }

        public long getMaxAge() {
            return maxAge;
        }

        public void setMaxAge(long maxAge) {
            this.maxAge = maxAge;
        }
    }

    public Cors getCors() {
        return cors;
    }

    public void setCors(Cors cors) {
        this.cors = cors;
    }

    public Xss getXss() {
        return xss;
    }

    public void setXss(Xss xss) {
        this.xss = xss;
    }

    public boolean isAccessLogEnabled() {
        return accessLogEnabled;
    }

    public void setAccessLogEnabled(boolean accessLogEnabled) {
        this.accessLogEnabled = accessLogEnabled;
    }

    public boolean isAccessLogStartLine() {
        return accessLogStartLine;
    }

    public void setAccessLogStartLine(boolean accessLogStartLine) {
        this.accessLogStartLine = accessLogStartLine;
    }

    public boolean isAccessLogFilterEnabled() {
        return accessLogFilterEnabled;
    }

    public void setAccessLogFilterEnabled(boolean accessLogFilterEnabled) {
        this.accessLogFilterEnabled = accessLogFilterEnabled;
    }

    public boolean isAccessLogRecordBody() {
        return accessLogRecordBody;
    }

    public void setAccessLogRecordBody(boolean accessLogRecordBody) {
        this.accessLogRecordBody = accessLogRecordBody;
    }

    public java.util.List<String> getAccessLogExcludeUrls() {
        return accessLogExcludeUrls;
    }

    public void setAccessLogExcludeUrls(java.util.List<String> accessLogExcludeUrls) {
        this.accessLogExcludeUrls = accessLogExcludeUrls;
    }

    public boolean isIpRegionEnabled() {
        return ipRegionEnabled;
    }

    public void setIpRegionEnabled(boolean ipRegionEnabled) {
        this.ipRegionEnabled = ipRegionEnabled;
    }
}
