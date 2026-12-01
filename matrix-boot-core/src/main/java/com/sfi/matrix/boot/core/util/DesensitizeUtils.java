package com.sfi.matrix.boot.core.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 脱敏工具统一入口：内置规则的裸值脱敏 + 编程式对象/集合脱敏。
 *
 * <p>命名约定（全体系统一）：类名 {@code DesensitizeUtils}，动作方法统一叫
 * {@code desensitize}，入参统一叫 {@code origin}，出参 String；规则只有这一份，
 * 注解序列化器、handler、日志导出等非 JSON 场景全部委托本类。</p>
 *
 * <p>掩码固定为四星 {@code ****}；源串过短不足以保留前后缀时整体打码。</p>
 *
 * @author lianghang
 */
public final class DesensitizeUtils {

    /** 统一掩码字符 */
    public static final String MASK = "****";

    /** 复用全工程统一 mapper：自带 JavaTimeModule，避免对象含时间字段时序列化失败。 */
    private static final ObjectMapper MAPPER = JsonUtils.getObjectMapper();

    private DesensitizeUtils() {
    }

    /**
     * 判断字符串是否已含掩码（即脱敏后的值）。
     *
     * <p>写入侧据此拒收前端回填的脱敏值——掩码值入库会永久覆盖明文且不可恢复。</p>
     */
    public static boolean isMasked(String value) {
        return value != null && value.contains(MASK);
    }

    // ------------------------------------------------------------------
    // 裸值脱敏：内置规则（handler 与非 JSON 场景共用）
    // ------------------------------------------------------------------

    /** 手机号：保留前 3 后 4，如 {@code 138****5678}。 */
    public static String phone(String origin) {
        if (StringUtils.isEmpty(origin)) {
            return origin;
        }
        if (origin.length() <= 7) {
            return MASK;
        }
        return origin.substring(0, 3) + MASK + origin.substring(origin.length() - 4);
    }

    /** 邮箱：保留首字符与域名，如 {@code a****@example.com}。 */
    public static String email(String origin) {
        if (StringUtils.isEmpty(origin)) {
            return origin;
        }
        int at = origin.indexOf('@');
        if (at <= 0) {
            return MASK;
        }
        return origin.charAt(0) + MASK + origin.substring(at);
    }

    /** 身份证号：保留前 6 后 4，如 {@code 110101****1234}。 */
    public static String idCard(String origin) {
        if (StringUtils.isEmpty(origin)) {
            return origin;
        }
        if (origin.length() <= 10) {
            return MASK;
        }
        return origin.substring(0, 6) + MASK + origin.substring(origin.length() - 4);
    }

    /** 银行卡号：保留前 4 后 4，如 {@code 6222****1234}。 */
    public static String bankCard(String origin) {
        if (StringUtils.isEmpty(origin)) {
            return origin;
        }
        if (origin.length() <= 8) {
            return MASK;
        }
        return origin.substring(0, 4) + MASK + origin.substring(origin.length() - 4);
    }

    /** 姓名：保留姓氏（单字姓名整体打码），如 {@code 张****}。 */
    public static String name(String origin) {
        if (StringUtils.isEmpty(origin)) {
            return origin;
        }
        return origin.length() == 1 ? MASK : origin.charAt(0) + MASK;
    }

    /**
     * 自定义打码：保留前 prefixKeep 位、后 suffixKeep 位，中间打码。
     *
     * <p>前后缀合计超过源串长度时按能保留的最大长度截取，不会越界。</p>
     */
    public static String custom(String origin, int prefixKeep, int suffixKeep) {
        if (StringUtils.isEmpty(origin)) {
            return origin;
        }
        int prefix = Math.min(prefixKeep, origin.length());
        int suffix = origin.length() - prefix >= suffixKeep ? suffixKeep : 0;
        return origin.substring(0, prefix) + MASK
                + (suffix > 0 ? origin.substring(origin.length() - suffix) : "");
    }

    // ------------------------------------------------------------------
    // 编程式脱敏：按字段上的 @DesensitizeBy 组合注解识别，返回副本不改原对象
    // ------------------------------------------------------------------

    /**
     * 对象脱敏：按字段注解把对象序列化为 JSON 再读回为同类型新对象。
     * 原对象保持明文不变，返回值才是脱敏副本。
     */
    public static <T> T desensitize(T origin) {
        if (origin == null) {
            return null;
        }
        try {
            String json = MAPPER.writeValueAsString(origin);
            @SuppressWarnings("unchecked")
            T copy = (T) MAPPER.readValue(json, origin.getClass());
            return copy;
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("对象脱敏失败: " + origin.getClass().getName(), ex);
        }
    }

    /** 集合脱敏：逐元素调用 {@link #desensitize(Object)}，返回新的 List，原集合不变。 */
    public static <T> List<T> desensitize(List<T> origin) {
        if (origin == null) {
            return null;
        }
        List<T> copy = new ArrayList<>(origin.size());
        for (T item : origin) {
            copy.add(desensitize(item));
        }
        return copy;
    }
}
