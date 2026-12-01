package com.sfi.matrix.boot.starter.web.log;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.common.accesslog.AccessIdentity;
import com.sfi.matrix.boot.common.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.common.accesslog.AccessLogRecord;
import com.sfi.matrix.boot.common.accesslog.AccessLogRecorder;
import com.sfi.matrix.boot.common.accesslog.AccessLogSanitizer;
import com.sfi.matrix.boot.common.constant.TraceConstants;
import com.sfi.matrix.boot.common.util.IpUtils;
import com.sfi.matrix.boot.starter.ip.IpRegionUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 统一访问日志 Filter：一次请求采集一条 {@link AccessLogRecord}，覆盖成功、业务失败、
 * 参数校验失败、权限拒绝、解密失败等全部到达 Servlet 的请求。
 *
 * <p>设计要点：
 * <ol>
 *   <li><b>位置</b>：最外层包住加解密 Filter——任何到达 Servlet 的请求都会被采集，含解密失败；
 *       明文由加解密侧写入 request attribute（{@link AccessLogAttributes#PLAIN_REQUEST_BODY} /
 *       {@link AccessLogAttributes#PLAIN_RESPONSE_BODY}）交付，读不到时回退到自身 wrapper 缓存（未加密请求）；</li>
 *   <li><b>可重复读</b>：用 Spring {@link ContentCachingRequestWrapper}/{@link ContentCachingResponseWrapper}
 *       缓存 body，finally 统一采集——不吞流、不影响 Controller 读取；</li>
 *   <li><b>明文安全</b>：入参/响应/异常一律过 {@link AccessLogSanitizer} 脱敏 + 截断，原文不进日志；
 *       二进制/流式/静态资源跳过；</li>
 *   <li><b>落库解耦</b>：只调 {@link AccessLogRecorder} 扩展点，不依赖任何业务实体；
 *       缺失实现时退化为一行纲要级文件日志；落库异常一律吞掉；</li>
 *   <li><b>身份桥接</b>：从 request attribute 读认证侧写入的 {@link AccessIdentity}——
 *       Filter 后置时 LoginContext 已清理，request attribute 才是稳定载体。</li>
 * </ol>
 *
 * @author lianghang
 */
public class AccessLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AccessLogFilter.class);

    private static final int REQUEST_BODY_LIMIT = 64 * 1024;
    private static final int RESPONSE_BODY_LIMIT = 64 * 1024;
    private static final int STACK_TRACE_LIMIT = 32 * 1024;
    private static final int UA_LIMIT = 500;
    private static final int ERROR_MSG_LIMIT = 1000;

    private final ObjectMapper objectMapper;
    private final ObjectProvider<AccessLogRecorder> recorderProvider;
    private final boolean recordBodyEnabled;
    private final List<String> excludeUrls;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public AccessLogFilter(ObjectMapper objectMapper, ObjectProvider<AccessLogRecorder> recorderProvider,
                           boolean recordBodyEnabled, List<String> excludeUrls) {
        this.objectMapper = objectMapper;
        this.recorderProvider = recorderProvider;
        this.recordBodyEnabled = recordBodyEnabled;
        this.excludeUrls = excludeUrls;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (excludeUrls != null) {
            String uri = request.getRequestURI();
            for (String pattern : excludeUrls) {
                if (pathMatcher.match(pattern, uri)) {
                    return true;
                }
            }
        }
        return "OPTIONS".equalsIgnoreCase(request.getMethod())
                || isStaticOrDocumentationPath(request.getRequestURI());
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        LocalDateTime beginTime = LocalDateTime.now();
        long startNanos = System.nanoTime();
        boolean captureBody = recordBodyEnabled && !isStreamingOrBinary(request);

        ContentCachingRequestWrapper requestWrapper = captureBody
                ? new ContentCachingRequestWrapper(request, REQUEST_BODY_LIMIT) : null;
        ContentCachingResponseWrapper responseWrapper = captureBody
                ? new ContentCachingResponseWrapper(response) : null;

        Throwable thrown = null;
        try {
            filterChain.doFilter(requestWrapper != null ? requestWrapper : request,
                    responseWrapper != null ? responseWrapper : response);
        } catch (Throwable t) {
            thrown = t;
            throw t;
        } finally {
            try {
                publish(buildRecord(request, requestWrapper, responseWrapper, beginTime, startNanos, thrown));
            } catch (Exception e) {
                log.debug("[access] 访问日志采集失败，不影响请求", e);
            } finally {
                // 必须回写，否则 ContentCachingResponseWrapper 吞掉响应体
                if (responseWrapper != null) {
                    responseWrapper.copyBodyToResponse();
                }
            }
        }
    }

    /** 采集并发布：有 Recorder 走落库，否则退化为纲要级文件日志。 */
    private void publish(AccessLogRecord record) {
        AccessLogRecorder recorder = recorderProvider == null ? null : recorderProvider.getIfAvailable();
        if (recorder != null) {
            try {
                recorder.record(record);
                return;
            } catch (Exception e) {
                log.warn("[access] 访问日志落库失败，降级文件日志: {}", e.getMessage());
            }
        }
        log.info("[access] {} {} status={} cost={}ms success={} traceId={}",
                record.getRequestMethod(), record.getRequestUri(), record.getHttpStatus(),
                record.getDurationMs(), record.getSuccess(), record.getTraceId());
    }

    private AccessLogRecord buildRecord(HttpServletRequest request,
                                        ContentCachingRequestWrapper requestWrapper,
                                        ContentCachingResponseWrapper responseWrapper,
                                        LocalDateTime beginTime, long startNanos, Throwable thrown) {
        AccessLogRecord record = new AccessLogRecord();

        // 链路：MDC 中的 traceId（TraceIdFilter 已写入；被清理前取）
        record.setTraceId(MDC.get(TraceConstants.TRACE_ID_KEY));

        // 身份：从 request attribute 读认证侧快照
        Object identity = request.getAttribute(AccessLogAttributes.IDENTITY);
        if (identity instanceof AccessIdentity) {
            AccessIdentity user = (AccessIdentity) identity;
            record.setUserId(user.getUserId());
            record.setUsername(user.getUsername());
            record.setUserType(user.getUserType());
            record.setTenantId(user.getTenantId());
            record.setDeviceId(user.getDeviceId());
        }

        // 请求事实
        record.setRequestMethod(request.getMethod());
        record.setRequestUri(request.getRequestURI());
        AccessLogSanitizer.Result query = AccessLogSanitizer.sanitizeQuery(request.getQueryString(), 1000);
        record.setQueryString(query.getValue());

        String ip = IpUtils.clientIp(request);
        record.setClientIp(ip);
        record.setIpRegion(truncate(IpRegionUtil.getRegion(ip), 128));

        String ua = request.getHeader(HttpHeaders.USER_AGENT);
        record.setUserAgent(truncate(ua, UA_LIMIT));
        record.setBrowser(truncate(UserAgentParser.browser(ua), 64));
        record.setOs(truncate(UserAgentParser.os(ua), 64));

        // 入参快照：优先加解密侧写入的明文，否则读自身 wrapper 缓存
        AccessLogSanitizer.Result body = resolveRequestBody(request, requestWrapper);
        record.setRequestBody(body.getValue());
        record.setRequestBodyTruncated(body.isTruncated());

        // 响应快照 + 结果码：优先加解密侧写入的明文，否则读自身 wrapper 缓存
        AccessLogSanitizer.Result resp = resolveResponseBody(request, responseWrapper);
        record.setResponseBody(resp.getValue());
        record.setResponseBodyTruncated(resp.isTruncated());
        applyResultCode(record, resp.getValue());

        // 异常与成败
        Throwable error = thrown != null ? thrown : extractSystemError(request);
        int status = responseWrapper != null ? responseWrapper.getStatus() : 200;
        record.setHttpStatus(status);
        record.setSuccess(isSuccess(status, record.getResultCode(), error));
        if (error != null) {
            record.setErrorMsg(AccessLogSanitizer.sanitizeText(
                    error.getClass().getSimpleName() + ": " + error.getMessage(), ERROR_MSG_LIMIT).getValue());
            record.setErrorStack(stackTrace(error));
        }

        // 时间与耗时：入口直记 beginTime，不反推
        LocalDateTime endTime = LocalDateTime.now();
        record.setBeginTime(beginTime);
        record.setEndTime(endTime);
        record.setDurationMs(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));

        return record;
    }

    /** 入参快照：明文 attribute（byte[]）优先，否则读缓存包装器，最后按 JSON 脱敏。 */
    private AccessLogSanitizer.Result resolveRequestBody(HttpServletRequest request,
                                                          ContentCachingRequestWrapper wrapper) {
        byte[] content = null;
        Object plain = request.getAttribute(AccessLogAttributes.PLAIN_REQUEST_BODY);
        if (plain instanceof byte[]) {
            content = (byte[]) plain;
        } else if (wrapper != null) {
            content = wrapper.getContentAsByteArray();
        }
        if (content == null || content.length == 0) {
            return new AccessLogSanitizer.Result(null, false);
        }
        String body = new String(content, charsetOf(request.getCharacterEncoding()));
        AccessLogSanitizer.Result sanitized = AccessLogSanitizer.sanitizeJson(body, REQUEST_BODY_LIMIT);
        boolean truncatedByCache = wrapper != null && content.length >= REQUEST_BODY_LIMIT
                && request.getContentLengthLong() > REQUEST_BODY_LIMIT;
        return new AccessLogSanitizer.Result(sanitized.getValue(),
                sanitized.isTruncated() || truncatedByCache);
    }

    /** 响应快照：明文 attribute（String）优先，否则读缓存包装器，再脱敏。 */
    private AccessLogSanitizer.Result resolveResponseBody(HttpServletRequest request,
                                                           ContentCachingResponseWrapper wrapper) {
        String body = null;
        Object plain = request.getAttribute(AccessLogAttributes.PLAIN_RESPONSE_BODY);
        if (plain instanceof String) {
            body = (String) plain;
        } else if (wrapper != null) {
            byte[] content = wrapper.getContentAsByteArray();
            if (content.length > 0) {
                body = new String(content, charsetOf(wrapper.getCharacterEncoding()));
            }
        }
        if (body == null || body.isEmpty()) {
            return new AccessLogSanitizer.Result(null, false);
        }
        return AccessLogSanitizer.sanitizeJson(body, RESPONSE_BODY_LIMIT);
    }

    /** 从明文响应 JSON 里解析业务码与消息（兼容标准 R 结构）。 */
    private void applyResultCode(AccessLogRecord record, String responseBody) {
        if (responseBody == null || responseBody.isEmpty()) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(responseBody);
            if (node == null || !node.isObject()) {
                return;
            }
            JsonNode code = node.get("code");
            JsonNode msg = node.get("message");
            if (code != null && code.isNumber()) {
                record.setResultCode(code.intValue());
            }
            if (msg != null && msg.isTextual()) {
                record.setResultMsg(truncate(msg.asText(), 255));
            }
        } catch (Exception ignored) {
            // 非 JSON 响应：不解析结果码
        }
    }

    private Throwable extractSystemError(HttpServletRequest request) {
        Object attribute = request.getAttribute(AccessLogAttributes.SYSTEM_EXCEPTION);
        return attribute instanceof Throwable ? (Throwable) attribute : null;
    }

    private boolean isSuccess(int httpStatus, Integer resultCode, Throwable error) {
        return error == null && httpStatus < 400 && (resultCode == null || resultCode == 0);
    }

    private String stackTrace(Throwable throwable) {
        if (throwable == null) {
            return null;
        }
        StringWriter writer = new StringWriter();
        throwable.printStackTrace(new PrintWriter(writer));
        return AccessLogSanitizer.truncate(writer.toString(), STACK_TRACE_LIMIT).getValue();
    }

    private Charset charsetOf(String encoding) {
        if (encoding == null || encoding.isEmpty()) {
            return StandardCharsets.UTF_8;
        }
        try {
            return Charset.forName(encoding);
        } catch (Exception e) {
            return StandardCharsets.UTF_8;
        }
    }

    private String truncate(String value, int max) {
        return AccessLogSanitizer.truncate(value, max).getValue();
    }

    private boolean isStreamingOrBinary(HttpServletRequest request) {
        String uri = request.getRequestURI().toLowerCase(Locale.ROOT);
        String accept = nullToEmpty(request.getHeader(HttpHeaders.ACCEPT)).toLowerCase(Locale.ROOT);
        String contentType = nullToEmpty(request.getContentType()).toLowerCase(Locale.ROOT);
        return accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE)
                || uri.contains("/stream") || uri.contains("/download")
                || uri.contains("/export") || uri.contains("/import/template")
                || uri.contains("/preview-range")
                || contentType.startsWith("multipart/")
                || contentType.contains("octet-stream");
    }

    private boolean isStaticOrDocumentationPath(String uri) {
        if (uri == null || uri.isEmpty()) {
            return false;
        }
        String path = uri.toLowerCase(Locale.ROOT);
        if ("/".equals(path) || "/favicon.ico".equals(path) || "/doc.html".equals(path)) {
            return true;
        }
        return path.startsWith("/assets/") || path.startsWith("/static/")
                || path.startsWith("/webjars/") || path.startsWith("/swagger-resources/")
                || path.startsWith("/v3/api-docs/")
                || path.endsWith(".js") || path.endsWith(".css") || path.endsWith(".map")
                || path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg")
                || path.endsWith(".gif") || path.endsWith(".svg") || path.endsWith(".ico")
                || path.endsWith(".woff") || path.endsWith(".woff2");
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
