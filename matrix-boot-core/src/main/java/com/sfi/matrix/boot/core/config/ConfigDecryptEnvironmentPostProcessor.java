package com.sfi.matrix.boot.core.config;

import com.sfi.matrix.boot.core.crypto.CryptoUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 配置密文解密：对形如 {@code ENC(密文)} 的配置值在 Environment 阶段解密为明文。
 *
 * <p>密钥只从环境变量 / JVM 系统属性读取（{@code MATRIX_CONFIG_CRYPTO_KEY} 或
 * {@code matrix.config.crypto-key}），绝不落配置文件——避免"密钥与密文同库"失去意义。
 * 未配置密钥时本处理器为 no-op：明文配置、dev/test 环境完全不受影响。</p>
 *
 * <p>算法由 {@code MATRIX_CONFIG_CRYPTO_ALGORITHM} 指定（AES / SM4，默认 AES），
 * 复用 {@link CryptoUtils} 对称解密（密文格式 {@code Base64(IV || 密文)}，key 为
 * Base64 的 16 字节对称密钥，可用 {@code CryptoUtils.generateSymmetricKey()} 生成）。</p>
 *
 * <p>解密失败 fail-fast：抛 {@link IllegalStateException} 拒绝启动，不静默降级为密文，
 * 且日志/异常信息不回显任何明文或密文内容。</p>
 *
 * <p>order 排在 {@code ConfigDataEnvironmentPostProcessor}（Spring Boot 内置，+10）之后、
 * 弱口令校验之前：先解密出明文，校验器才能判断真实口令是否为弱值。</p>
 *
 * @author lianghang
 */
public class ConfigDecryptEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ConfigDecryptEnvironmentPostProcessor.class);

    /** 密文占位符前缀 */
    private static final String PREFIX = "ENC(";
    private static final String SUFFIX = ")";

    /** 密钥环境变量 / 系统属性名 */
    private static final String KEY_ENV = "MATRIX_CONFIG_CRYPTO_KEY";
    private static final String KEY_PROPERTY = "matrix.config.crypto-key";
    /** 算法环境变量 / 系统属性名 */
    private static final String ALG_ENV = "MATRIX_CONFIG_CRYPTO_ALGORITHM";
    private static final String ALG_PROPERTY = "matrix.config.crypto-algorithm";

    /** 排在 ConfigData(+10) 之后、弱口令校验(+21) 之前 */
    private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 20;

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String key = resolve(KEY_ENV, KEY_PROPERTY);
        if (key == null || key.trim().isEmpty()) {
            // 未配置密钥：明文配置 / 开发环境，直接跳过
            return;
        }
        String algorithm = resolve(ALG_ENV, ALG_PROPERTY);
        if (algorithm == null || algorithm.trim().isEmpty()) {
            algorithm = "AES";
        }

        MutablePropertySources sources = environment.getPropertySources();
        Map<String, Object> decrypted = new LinkedHashMap<>();
        // 同一 name 只由优先级最高的 PropertySource 决定，避免低优先级密文覆盖高优先级明文
        Set<String> seen = new HashSet<>();
        for (PropertySource<?> source : sources) {
            if (!(source instanceof EnumerablePropertySource)) {
                continue;
            }
            for (String name : ((EnumerablePropertySource<?>) source).getPropertyNames()) {
                if (!seen.add(name)) {
                    continue;
                }
                Object value = source.getProperty(name);
                if (value instanceof String && isEncrypted((String) value)) {
                    String plain = decrypt((String) value, algorithm, key);
                    decrypted.put(name, plain);
                }
            }
        }
        if (!decrypted.isEmpty()) {
            sources.addFirst(new MapPropertySource("matrixDecryptedConfig", decrypted));
            log.info("[config-decrypt] 已解密 {} 项配置密文（算法 {}）", decrypted.size(), algorithm);
        }
    }

    private String decrypt(String ciphertext, String algorithm, String key) {
        String body = ciphertext.substring(PREFIX.length(), ciphertext.length() - SUFFIX.length()).trim();
        try {
            return CryptoUtils.decrypt(algorithm, key, body);
        } catch (Exception e) {
            // 不回显密文/密钥/明文，避免日志泄露
            throw new IllegalStateException("[config-decrypt] 配置密文解密失败：请检查 "
                    + KEY_ENV + " 密钥与密文是否匹配、密文是否为合法 ENC(...) 格式", e);
        }
    }

    private static boolean isEncrypted(String value) {
        String v = value.trim();
        return v.startsWith(PREFIX) && v.endsWith(SUFFIX) && v.length() > PREFIX.length() + SUFFIX.length();
    }

    /** 先读环境变量，再读 JVM 系统属性 */
    private static String resolve(String envName, String propertyName) {
        String v = System.getenv(envName);
        if (v != null && !v.trim().isEmpty()) {
            return v;
        }
        return System.getProperty(propertyName);
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
