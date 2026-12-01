package com.sfi.matrix.boot.web.response;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 全局响应包装配置：默认开启，关闭后 Controller 返回值不再自动包装为 R。
 *
 * @author lianghang
 */
@ConfigurationProperties(prefix = "matrix-boot.response-wrap")
public class ResponseWrapProperties {

    /** 是否开启全局响应包装，默认 true */
    private boolean enabled = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
