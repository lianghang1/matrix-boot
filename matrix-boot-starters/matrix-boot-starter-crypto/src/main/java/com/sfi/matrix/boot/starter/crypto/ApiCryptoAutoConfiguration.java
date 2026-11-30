package com.sfi.matrix.boot.starter.crypto;

import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 接口传输加解密的配置校验：启用时必须配私钥，缺失即启动失败（不允许静默降级）。
 *
 * <p>算法能力在 {@link CryptoUtils}（无状态静态工具），不注册算法 Bean——
 * 框架 Advice 与业务代码都直接调工具类，算法类型/密钥按调用场景传入。本类只负责
 * 启动时校验 api-crypto 配置的完整性，并把 {@link ApiCryptoProperties} 注册成 Bean
 * 供 security starter 的判定/Advice 读取模式与路径排除。</p>
 *
 * @author lianghang
 */
@Configuration
@EnableConfigurationProperties(ApiCryptoProperties.class)
@ConditionalOnProperty(prefix = "matrix-boot.api-crypto", name = "enabled", havingValue = "true")
public class ApiCryptoAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ApiCryptoAutoConfiguration.class);

    private final ApiCryptoProperties properties;

    public ApiCryptoAutoConfiguration(ApiCryptoProperties properties) {
        this.properties = properties;
        validate();
    }

    private void validate() {
        if (StringUtils.isBlank(properties.getPrivateKey())) {
            throw new IllegalStateException(
                    "matrix-boot.api-crypto.private-key 未配置：接口传输加密需要私钥，请通过环境变量注入（禁止硬编码）");
        }
        // 私钥格式校验：让启动即失败，而不是等第一个请求才暴露
        if ("SM2".equalsIgnoreCase(properties.getAsymmetric())) {
            new Sm2AsymmetricCipher(properties.getPrivateKey());
        } else {
            new RsaAsymmetricCipher(properties.getPrivateKey());
        }
        log.info("[api-crypto] 启用校验通过: mode={}, symmetric={}, asymmetric={}",
                properties.getMode(), properties.getSymmetric(), properties.getAsymmetric());
    }
}
