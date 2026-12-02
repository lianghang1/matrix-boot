package com.sfi.matrix.boot.core.config;

import com.sfi.matrix.boot.core.crypto.CryptoUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 配置密文解密 + 生产弱口令守卫的单元测试。
 *
 * @author lianghang
 */
class SecretGuardEnvironmentTest {

    private static final String KEY_ENV = "MATRIX_CONFIG_CRYPTO_KEY";
    private static final String KEY_PROPERTY = "matrix.config.crypto-key";

    @AfterEach
    void cleanUp() {
        System.clearProperty(KEY_PROPERTY);
        System.clearProperty("matrix.config.crypto-algorithm");
    }

    // ---------- 配置密文解密 ----------

    @Test
    void noKey_isNoop() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("spring.datasource.password", "ENC(abcdef)");
        new ConfigDecryptEnvironmentPostProcessor().postProcessEnvironment(env, null);
        assertEquals("ENC(abcdef)", env.getProperty("spring.datasource.password"));
    }

    @Test
    void decryptsAesCiphertext() {
        String key = CryptoUtils.generateSymmetricKey();
        System.setProperty(KEY_PROPERTY, key);
        String cipher = CryptoUtils.encrypt("AES", key, "S3cretP@ss");
        MockEnvironment env = new MockEnvironment();
        env.setProperty("spring.datasource.password", "ENC(" + cipher + ")");

        new ConfigDecryptEnvironmentPostProcessor().postProcessEnvironment(env, null);

        assertEquals("S3cretP@ss", env.getProperty("spring.datasource.password"));
    }

    @Test
    void decryptsSm4Ciphertext() {
        String key = CryptoUtils.generateSymmetricKey();
        System.setProperty(KEY_PROPERTY, key);
        System.setProperty("matrix.config.crypto-algorithm", "SM4");
        String cipher = CryptoUtils.encrypt("SM4", key, "sm4Secret");
        MockEnvironment env = new MockEnvironment();
        env.setProperty("spring.redis.password", "ENC(" + cipher + ")");

        new ConfigDecryptEnvironmentPostProcessor().postProcessEnvironment(env, null);

        assertEquals("sm4Secret", env.getProperty("spring.redis.password"));
    }

    @Test
    void badCiphertext_failsFastWithoutLeaking() {
        String key = CryptoUtils.generateSymmetricKey();
        System.setProperty(KEY_PROPERTY, key);
        MockEnvironment env = new MockEnvironment();
        env.setProperty("spring.datasource.password", "ENC(not-a-valid-cipher)");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ConfigDecryptEnvironmentPostProcessor().postProcessEnvironment(env, null));
        // 异常信息不含密文
        assertFalse(ex.getMessage().contains("not-a-valid-cipher"));
    }

    // ---------- 生产弱口令守卫 ----------

    @Test
    void nonProd_isSkipped() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev");
        env.setProperty("spring.datasource.password", "root");
        assertDoesNotThrow(() -> new ProductionSecretGuardEnvironmentPostProcessor().postProcessEnvironment(env, null));
    }

    @Test
    void prodWithWeakPassword_isRejectedWithoutLeaking() {
        MockEnvironment env = prodEnv("root");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ProductionSecretGuardEnvironmentPostProcessor().postProcessEnvironment(env, null));
        assertTrue(ex.getMessage().contains("spring.datasource.password"));
        assertFalse(ex.getMessage().contains("root")); // 不回显明文
    }

    @Test
    void prodWithStrongPassword_passes() {
        MockEnvironment env = prodEnv("Str0ng!Pass#2026");
        assertDoesNotThrow(() -> new ProductionSecretGuardEnvironmentPostProcessor().postProcessEnvironment(env, null));
    }

    @Test
    void prodWithBlankPassword_isRejected() {
        MockEnvironment env = prodEnv("");
        assertThrows(IllegalStateException.class,
                () -> new ProductionSecretGuardEnvironmentPostProcessor().postProcessEnvironment(env, null));
    }

    @Test
    void guardDisabled_isSkipped() {
        MockEnvironment env = prodEnv("root");
        env.setProperty("matrix-boot.security.secret-guard.enabled", "false");
        assertDoesNotThrow(() -> new ProductionSecretGuardEnvironmentPostProcessor().postProcessEnvironment(env, null));
    }

    @Test
    void decryptThenGuard_seesPlaintext() {
        String key = CryptoUtils.generateSymmetricKey();
        System.setProperty(KEY_PROPERTY, key);
        String cipher = CryptoUtils.encrypt("AES", key, "root"); // 密文形态的弱口令
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.datasource.password", "ENC(" + cipher + ")");

        new ConfigDecryptEnvironmentPostProcessor().postProcessEnvironment(env, null);
        // 解密后是弱值 root，应被守卫拦截
        assertThrows(IllegalStateException.class,
                () -> new ProductionSecretGuardEnvironmentPostProcessor().postProcessEnvironment(env, null));
    }

    /** 构造一个 prod 环境，且三项默认口令都设为强值，只覆盖 DB 口令 */
    private static MockEnvironment prodEnv(String dbPassword) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("spring.datasource.password", dbPassword);
        env.setProperty("spring.redis.password", "Redis!Str0ng#9");
        env.setProperty("matrix.platform.admin.password", "Admin!P@ss2026");
        return env;
    }
}
