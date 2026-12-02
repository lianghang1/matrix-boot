package com.sfi.matrix.boot.core.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生产弱口令启动守卫：仅 {@code prod} profile 生效，检测关键口令是否仍为默认弱值，命中即拒绝启动。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li><b>仅 prod 生效</b>：dev / test profile 完全不启用，本地开发与测试不受影响；</li>
 *   <li><b>待检项可配</b>：默认覆盖 DB / Redis / 平台管理员口令，业务可用
 *       {@code matrix-boot.security.secret-guard.keys} 追加自定义口令项；</li>
 *   <li><b>弱值清单可配</b>：默认 {@code root,admin,admin123,123456,password,空值}，可用
 *       {@code matrix-boot.security.secret-guard.weak-values} 覆盖；</li>
 *   <li><b>不回显明文</b>：日志与异常只报出问题的配置 key，不打印口令值；</li>
 *   <li><b>与 ENC 解密协同</b>：order({@code +21}) 晚于配置解密({@code +20})，
 *       校验的是解密后的明文——密文形态的强口令不会被误判为弱值。</li>
 * </ul>
 *
 * <p>配置示例（application-prod.yml）：</p>
 * <pre>
 * matrix-boot:
 *   security:
 *     secret-guard:
 *       enabled: true
 *       keys: spring.datasource.password,spring.redis.password,matrix.platform.admin.password
 *       weak-values: root,admin,admin123,123456,password
 * </pre>
 *
 * @author lianghang
 */
public class ProductionSecretGuardEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ProductionSecretGuardEnvironmentPostProcessor.class);

    private static final String PREFIX = "matrix-boot.security.secret-guard";
    private static final String PROD = "prod";

    /** 默认待检口令项：DB / Redis / 平台管理员 */
    private static final List<String> DEFAULT_KEYS = Collections.unmodifiableList(Arrays.asList(
            "spring.datasource.password",
            "spring.redis.password",
            "matrix.platform.admin.password"));

    /** 默认弱值（小写比较，含空串） */
    private static final List<String> DEFAULT_WEAK = Collections.unmodifiableList(Arrays.asList(
            "root", "admin", "admin123", "123456", "password", "12345678", ""));
    /** order 晚于配置解密(+20) */
    private static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 21;

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!isProd(environment)) {
            return;
        }
        boolean enabled = environment.getProperty(PREFIX + ".enabled", Boolean.class, true);
        if (!enabled) {
            log.warn("[secret-guard] prod 环境已关闭弱口令校验（matrix-boot.security.secret-guard.enabled=false）");
            return;
        }

        List<String> keys = csv(environment.getProperty(PREFIX + ".keys", String.class));
        if (keys.isEmpty()) {
            keys = DEFAULT_KEYS;
        }
        List<String> weak = csv(environment.getProperty(PREFIX + ".weak-values", String.class));
        if (weak.isEmpty()) {
            weak = DEFAULT_WEAK;
        }

        Map<String, String> offenders = new LinkedHashMap<>();
        for (String key : keys) {
            String value = environment.getProperty(key.trim());
            if (value == null || isWeak(value, weak)) {
                // 只记 key，不记 value
                offenders.put(key.trim(), value == null ? "<缺失>" : "<弱值>");
            }
        }
        if (!offenders.isEmpty()) {
            throw new IllegalStateException("[secret-guard] 生产环境检测到弱口令/缺失配置，拒绝启动：" 
                    + offenders.keySet()
                    + "。请通过环境变量注入强口令后重启，或调整 " 
                    + PREFIX + ".weak-values（禁止回显明文）。");
        }
        log.info("[secret-guard] prod 弱口令校验通过，共检查 {} 项", keys.size());
    }

    private static boolean isProd(ConfigurableEnvironment environment) {
        for (String profile : environment.getActiveProfiles()) {
            if (PROD.equalsIgnoreCase(profile)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWeak(String value, List<String> weak) {
        String v = value.trim().toLowerCase();
        for (String w : weak) {
            if (w.trim().toLowerCase().equals(v)) {
                return true;
            }
        }
        return false;
    }

    /** 兼容逗号分隔的字符串配置 */
    @SuppressWarnings("unchecked")
    private static List<String> csv(String value) {
        if (value == null || value.trim().isEmpty()) {
            return Collections.emptyList();
        }
        return Arrays.asList(value.split(","));
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
