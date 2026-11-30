package com.sfi.matrix.boot.common.apicrypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 接口传输加解密配置，前缀 {@code matrix-boot.api-crypto}。
 *
 * <p>由 crypto starter 装配加解密算法、security starter 装配判定与 Advice 共用——
 * 放 common 避免两个 starter 互相依赖。默认关闭，显式开启且配好私钥后才生效。</p>
 *
 * @author lianghang
 */
@ConfigurationProperties(prefix = "matrix-boot.api-crypto")
public class ApiCryptoProperties {

    /** 是否启用接口传输加解密（默认关闭）。 */
    private boolean enabled = false;

    /**
     * 判定模式：
     * <ul>
     *   <li>{@code annotation}（默认）：默认不加密，标 {@code @ApiCrypto} 才加密；</li>
     *   <li>{@code global}：默认全加密，标 {@code @ApiCryptoIgnore} 才豁免。</li>
     * </ul>
     * 启动期一次性判定，不做运行时切换。
     */
    private Mode mode = Mode.ANNOTATION;

    /** 对称算法：AES（默认，AES-128-CBC）| SM4（国密 SM4-CBC）。 */
    private String symmetric = "AES";

    /** 非对称算法：RSA（默认，RSA-2048）| SM2（国密）。 */
    private String asymmetric = "RSA";

    /** 非对称私钥（Base64 PKCS#8），必须环境变量注入，禁止硬编码。 */
    private String privateKey;

    /** global 模式下的路径豁免清单（ant 风格），如 /actuator/**、/auth/login。 */
    private List<String> excludePaths = new ArrayList<>();

    /** 时间戳有效窗口（秒），默认 300（±5 分钟）。 */
    private long timestampWindowSeconds = 300;

    /** nonce 去重缓存 TTL（秒），默认 300。 */
    private long nonceTtlSeconds = 300;

    /** 请求体对称 key 字段名（外层信封），默认 encKey。 */
    private String keyField = "encKey";

    /** 请求体密文字段名（外层信封），默认 data。 */
    private String dataField = "data";

    public enum Mode {
        ANNOTATION, GLOBAL
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    public String getSymmetric() {
        return symmetric;
    }

    public void setSymmetric(String symmetric) {
        this.symmetric = symmetric;
    }

    public String getAsymmetric() {
        return asymmetric;
    }

    public void setAsymmetric(String asymmetric) {
        this.asymmetric = asymmetric;
    }

    public String getPrivateKey() {
        return privateKey;
    }

    public void setPrivateKey(String privateKey) {
        this.privateKey = privateKey;
    }

    public List<String> getExcludePaths() {
        return excludePaths;
    }

    public void setExcludePaths(List<String> excludePaths) {
        this.excludePaths = excludePaths;
    }

    public long getTimestampWindowSeconds() {
        return timestampWindowSeconds;
    }

    public void setTimestampWindowSeconds(long timestampWindowSeconds) {
        this.timestampWindowSeconds = timestampWindowSeconds;
    }

    public long getNonceTtlSeconds() {
        return nonceTtlSeconds;
    }

    public void setNonceTtlSeconds(long nonceTtlSeconds) {
        this.nonceTtlSeconds = nonceTtlSeconds;
    }

    public String getKeyField() {
        return keyField;
    }

    public void setKeyField(String keyField) {
        this.keyField = keyField;
    }

    public String getDataField() {
        return dataField;
    }

    public void setDataField(String dataField) {
        this.dataField = dataField;
    }
}
