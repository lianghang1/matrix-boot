package com.sfi.matrix.boot.common.accesslog;

import java.util.regex.Pattern;

/**
 * 访问日志文本净化器：脱敏 + 截断，纯字符串处理、零外部依赖。
 *
 * <p>所有进入访问日志的文本（入参、响应、query、异常消息、堆栈）都必须先过本类：
 * 敏感字段（密码/令牌/密钥等）值置为 {@code ***}，再按上限截断——原文不进日志，
 * 防止凭据泄漏与超大 body 撑爆存储。</p>
 *
 * @author lianghang
 */
public final class AccessLogSanitizer {

    /** JSON 中敏感字段的值脱敏：保留字段名，替换引号内的值。 */
    private static final Pattern SENSITIVE_JSON = Pattern.compile(
            "(\"(?:password|passwd|pwd|secret|appSecret|token|accessToken|refreshToken|"
                    + "authorization|apiKey|accessKey|secretKey|privateKey|oldPassword|"
                    + "newPassword|adminPassword|code|authCode|smsCode|vcode)\"\\s*:\\s*\")([^\"]*)(\")",
            Pattern.CASE_INSENSITIVE);

    /** URL query 中敏感参数：key=value 形式，vlue 到 & 为止。 */
    private static final Pattern SENSITIVE_QUERY = Pattern.compile(
            "((?:password|passwd|pwd|secret|token|accessToken|authorization|apiKey|accessKey|"
                    + "code|authCode|smsCode|vcode)=)([^&]*)",
            Pattern.CASE_INSENSITIVE);

    /** Bearer Token 头。 */
    private static final Pattern BEARER = Pattern.compile("(?i)(Bearer\\s+)[^\\s,;]+");

    private AccessLogSanitizer() {
    }

    /** 对 JSON 文本脱敏并截断，返回净化结果（含是否截断标记）。 */
    public static Result sanitizeJson(String text, int maxLength) {
        if (text == null || text.isEmpty()) {
            return new Result(null, false);
        }
        String masked = SENSITIVE_JSON.matcher(text).replaceAll("$1***$3");
        masked = BEARER.matcher(masked).replaceAll("$1***");
        return truncate(masked, maxLength);
    }

    /** 对 query string 脱敏并截断。 */
    public static Result sanitizeQuery(String query, int maxLength) {
        if (query == null || query.isEmpty()) {
            return new Result(null, false);
        }
        return truncate(SENSITIVE_QUERY.matcher(query).replaceAll("$1***"), maxLength);
    }

    /** 对任意文本脱敏（token/password 的模式）+ 截断；用于异常消息等。 */
    public static Result sanitizeText(String text, int maxLength) {
        if (text == null || text.isEmpty()) {
            return new Result(null, false);
        }
        String masked = SENSITIVE_JSON.matcher(text).replaceAll("$1***$3");
        masked = SENSITIVE_QUERY.matcher(masked).replaceAll("$1***");
        masked = BEARER.matcher(masked).replaceAll("$1***");
        return truncate(masked, maxLength);
    }

    /** 纯截断（不改内容），返回是否发生截断。 */
    public static Result truncate(String text, int maxLength) {
        if (text == null) {
            return new Result(null, false);
        }
        if (maxLength > 0 && text.length() > maxLength) {
            return new Result(text.substring(0, maxLength) + "...", true);
        }
        return new Result(text, false);
    }

    /** 净化结果：文本 + 是否被截断。 */
    public static final class Result {
        private final String value;
        private final boolean truncated;

        public Result(String value, boolean truncated) {
            this.value = value;
            this.truncated = truncated;
        }

        public String getValue() {
            return value;
        }

        public boolean isTruncated() {
            return truncated;
        }
    }
}
