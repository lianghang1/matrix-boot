package com.sfi.matrix.boot.common.apicrypto;

/**
 * 请求外层信封（明文）：{@code {"encKey": "...", "data": "..."}}。
 *
 * <p>{@code encKey} 是非对称加密后的对称 key（Base64），{@code data} 是对称加密后的
 * 内层载荷密文（Base64，内含 IV）。外层是唯一暴露在明文里的结构，不含任何业务字段。</p>
 *
 * @author lianghang
 */
public class ApiCryptoEnvelope {

    /** 非对称加密后的对称 key（Base64）。 */
    private String encKey;

    /** 对称加密后的内层载荷密文（Base64，内含 IV）。 */
    private String data;

    public ApiCryptoEnvelope() {
    }

    public ApiCryptoEnvelope(String encKey, String data) {
        this.encKey = encKey;
        this.data = data;
    }

    public String getEncKey() {
        return encKey;
    }

    public void setEncKey(String encKey) {
        this.encKey = encKey;
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }
}
