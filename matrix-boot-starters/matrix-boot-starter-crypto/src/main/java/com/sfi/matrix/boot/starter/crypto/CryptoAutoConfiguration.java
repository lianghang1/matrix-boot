package com.sfi.matrix.boot.starter.crypto;

import com.sfi.matrix.boot.common.util.StringUtils;
import com.sfi.matrix.boot.common.crypto.DataCipher;
import com.sfi.matrix.boot.common.crypto.DataCipherHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 加密自动装配器，按 {@code matrix-boot.crypto.type} 装配 {@code DataCipher} 并安装到 Holder。
 *
 * <p>Holder 静态持有的实例供 JPA {@code AttributeConverter} 等非 Spring Bean 场景读取，
 * 因此装配时必须显式安装，而不能只注册 Bean。密钥缺失时启动即失败——敏感字段加密
 * 不允许静默降级为明文。</p>
 *
 * <p>配置示例：</p>
 * <pre>
 * matrix:
 *   crypto:
 *     type: SM4            # 信创环境切国密；默认 AES
 *     key: ${MATRIX_CRYPTO_KEY}
 * </pre>
 *
 * @author lianghang
 */
@Configuration
@EnableConfigurationProperties(CryptoPropertiesHolder.class)
// 只在配置了 crypto.key 时装配存储加密：未配置说明该应用不用字段级存储加密，
// 不应强制要求密钥（security 依赖本 starter 后，无条件装配会让纯安全场景启动失败）。
// 真用了 @Convert 但漏配 key 时，DataCipherHolder.get() 会给出明确报错。
@ConditionalOnProperty(prefix = "matrix-boot.crypto", name = "key")
public class CryptoAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(CryptoAutoConfiguration.class);

    /** application.yml 里的开发默认值；出现即说明未做环境变量注入。 */
    private static final String DEV_DEFAULT_KEY = "dev-only-key-change-me";

    @Bean
    @ConditionalOnMissingBean(DataCipher.class)
    public DataCipher dataCipher(CryptoPropertiesHolder properties) {
        if (StringUtils.isBlank(properties.getKey())) {
            throw new IllegalStateException(
                    "matrix-boot.crypto.key 未配置：敏感字段加密需要密钥，请通过环境变量注入（参考 .env.example）");
        }
        if (DEV_DEFAULT_KEY.equals(properties.getKey())) {
            log.warn("[crypto] 正在使用开发默认密钥，密文不具备保密性——生产/信创环境必须设置 MATRIX_CRYPTO_KEY 环境变量");
        }
        boolean sm4 = "SM4".equalsIgnoreCase(properties.getType());
        DataCipher cipher = sm4
                ? new Sm4DataCipher(properties.getKey())
                : new AesDataCipher(properties.getKey());
        DataCipherHolder.install(cipher);
        log.info("[crypto] DataCipher 已装配: {}（{} 位密钥）",
                sm4 ? "SM4-CBC 国密" : "AES-256-GCM", sm4 ? 128 : 256);
        return cipher;
    }
}
