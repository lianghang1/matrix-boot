package com.sfi.matrix.boot.starter.security.apicrypto.filter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sfi.matrix.boot.common.accesslog.AccessIdentity;
import com.sfi.matrix.boot.common.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.common.accesslog.AccessLogRecord;
import com.sfi.matrix.boot.common.accesslog.AccessLogRecorder;
import com.sfi.matrix.boot.common.accesslog.AccessLogSanitizer;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoEnvelope;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.constant.FilterOrder;
import com.sfi.matrix.boot.common.constant.TraceConstants;
import com.sfi.matrix.boot.common.exception.BizException;
import com.sfi.matrix.boot.common.exception.GlobalErrorCode;
import com.sfi.matrix.boot.common.result.R;
import com.sfi.matrix.boot.common.util.IpUtils;
import com.sfi.matrix.boot.starter.crypto.CryptoUtils;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoNonceStore;
import com.sfi.matrix.boot.starter.security.filter.CachedBodyRequestWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ContentCachingResponseWrapper;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * 接口传输加解密 Filter：把原 RequestBodyAdvice/ResponseBodyAdvice 的逻辑平移到 Filter 层。
 *
 * <p>为什么平移：统一访问日志 AccessLogFilter 必须读到「解密后的明文 body」与「加密前的明文响应」。
 * Advice 在 DispatcherServlet 内部，Filter 在外侧——若加解密留在 Advice，AccessLogFilter 只能读到
 * 密文。把加解密提到 Filter 并锁死顺序 API_CRYPTO &lt; ACCESS_LOG，即可保证访问日志读到明文。</p>
 *
 * <p>处理流程：
 * <ol>
 *   <li>请求侧：RequestMappingHandlerMapping 解析 HandlerMethod → 判定是否加密 → 读外层信封
 *       → 私钥解 key → 对称解 payload → 时间戳/nonce 防重放 → key 存入 ApiCryptoContext
 *       → 用明文 body 重建 request 交下游；</li>
 *   <li>响应侧：ContentCachingResponseWrapper 捕获业务写入的明文 → 解析 R → 加密 data
 *       → 重写响应字节。</li>
 * </ol>
 *
 * <p>解密失败发生在 DispatcherServlet 之前，ControllerAdvice 够不到，因此本 Filter 自行写回明文
 * {@code R.fail(CRYPTO_ERROR)}，并把异常写入 request attribute 供访问日志记录。</p>
 *
 * @author lianghang
 */
public class ApiCryptoFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ApiCryptoFilter.class);
    private static final Charset UTF8 = StandardCharsets.UTF_8;

    private final ApiCryptoModeResolver resolver;
    private final ObjectMapper objectMapper;
    private final ApiCryptoProperties properties;
    private final ApiCryptoNonceStore nonceStore;
    private final RequestMappingHandlerMapping handlerMapping;
    private final ObjectProvider<AccessLogRecorder> recorderProvider;

    public ApiCryptoFilter(ApiCryptoModeResolver resolver, ObjectMapper objectMapper,
                           ApiCryptoProperties properties, ApiCryptoNonceStore nonceStore,
                           RequestMappingHandlerMapping handlerMapping,
                           ObjectProvider<AccessLogRecorder> recorderProvider) {
        this.resolver = resolver;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.nonceStore = nonceStore;
        this.handlerMapping = handlerMapping;
        this.recorderProvider = recorderProvider;
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        HandlerMethod handlerMethod = resolveHandlerMethod(request);
        boolean encrypt = resolver.shouldEncrypt(handlerMethod, request.getRequestURI())
                && isJsonRequest(request);

        HttpServletRequest requestToUse = request;
        if (encrypt) {
            try {
                requestToUse = decryptRequest(request);
            } catch (BizException e) {
                handleDecryptFailure(request, response, e);
                return;
            } catch (Exception e) {
                log.warn("[api-crypto] 请求解密失败: {}", e.getMessage());
                handleDecryptFailure(request, response,
                        new BizException(GlobalErrorCode.CRYPTO_ERROR, "请求数据解密失败"));
                return;
            }
        }

        ContentCachingResponseWrapper responseWrapper = new ContentCachingResponseWrapper(response);
        try {
            filterChain.doFilter(requestToUse, responseWrapper);
            if (encrypt && ApiCryptoContext.hasSymmetricKey()) {
                encryptResponse(responseWrapper, ApiCryptoContext.getSymmetricKey());
            }
        } finally {
            responseWrapper.copyBodyToResponse();
            ApiCryptoContext.clear();
        }
    }

    /** 请求侧解密：信封 → key → payload → 防重放 → 明文 request。 */
    private HttpServletRequest decryptRequest(HttpServletRequest request) throws Exception {
        byte[] raw = readAll(request.getInputStream());
        String json = new String(raw, UTF8);
        ApiCryptoEnvelope envelope = objectMapper.readValue(json, ApiCryptoEnvelope.class);
        if (envelope == null || isBlank(envelope.getEncKey()) || isBlank(envelope.getData())) {
            throw new BizException(GlobalErrorCode.CRYPTO_ERROR, "加密报文缺少 encKey 或 data");
        }

        // 1) 私钥解出对称 key
        String key = CryptoUtils.asymmetricDecrypt(
                properties.getAsymmetric(), properties.getPrivateKey(), envelope.getEncKey());

        // 2) 对称 key 解出内层载荷
        String payloadJson = CryptoUtils.decrypt(properties.getSymmetric(), key, envelope.getData());
        JsonNode payload = objectMapper.readTree(payloadJson);
        JsonNode body = payload.get("body");
        if (body == null || body.isNull()) {
            throw new BizException(GlobalErrorCode.CRYPTO_ERROR, "加密报文缺少 body");
        }

        // 3) 防重放
        validateReplay(payload);

        // 4) key 存上下文（响应加密复用）
        ApiCryptoContext.setSymmetricKey(key);

        // 5) 用明文 body 重建 request——下游与访问日志都读到明文
        byte[] plainBytes = objectMapper.writeValueAsBytes(body);
        return new CachedBodyRequestWrapper(request, plainBytes);
    }

    /**
     * 响应侧加密：读缓存的明文 R → 加密 data → 重写。
     *
     * <p>只处理标准 R 结构（有 {@code code} 字段）且 data 非 null 的响应；非 R、data 为空
     * 原样放行。加密的是 data 节点的 JSON 文本，客户端解密后再 JSON.parse 还原业务对象。</p>
     */
    private void encryptResponse(ContentCachingResponseWrapper wrapper, String key) throws IOException {
        byte[] content = wrapper.getContentAsByteArray();
        if (content.length == 0) {
            return;
        }
        Charset charset = charsetOf(wrapper.getCharacterEncoding());
        String body = new String(content, charset);
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception e) {
            return; // 非 JSON 响应不加密
        }
        if (root == null || !root.isObject() || root.get("code") == null) {
            return; // 非标准 R 结构
        }
        JsonNode dataNode = root.get("data");
        if (dataNode == null || dataNode.isNull()) {
            return;
        }
        ObjectNode objectRoot = (ObjectNode) root;
        try {
            String dataJson = objectMapper.writeValueAsString(dataNode);
            String cipher = CryptoUtils.encrypt(properties.getSymmetric(), key, dataJson);
            objectRoot.put("data", cipher);
            byte[] encrypted = objectMapper.writeValueAsBytes(objectRoot);
            wrapper.resetBuffer();
            wrapper.getOutputStream().write(encrypted);
        } catch (Exception e) {
            log.error("[api-crypto] 响应加密失败: {}", e.getMessage(), e);
            throw new IllegalStateException("响应数据加密失败", e);
        }
    }

    /** 防重放：时间戳窗口 + nonce 去重。 */
    private void validateReplay(JsonNode payload) {
        JsonNode tsNode = payload.get("timestamp");
        JsonNode nonceNode = payload.get("nonce");
        long timestamp = tsNode == null ? 0 : tsNode.asLong();
        String nonce = nonceNode == null ? null : nonceNode.asText();

        long now = System.currentTimeMillis();
        long windowMillis = properties.getTimestampWindowSeconds() * 1000L;
        if (timestamp <= 0 || Math.abs(now - timestamp) > windowMillis) {
            throw new BizException(GlobalErrorCode.CRYPTO_ERROR, "请求时间戳超出有效窗口");
        }
        if (nonceStore != null && !nonceStore.tryOccupy(nonce)) {
            throw new BizException(GlobalErrorCode.CRYPTO_ERROR, "重复请求（nonce 已使用）");
        }
    }

    /**
     * 解密失败：发生在 DispatcherServlet 之前，ControllerAdvice 与 AccessLogFilter（内层）
     * 都够不到。本方法自行写回明文 {@code R.fail}，并落一条精简访问日志——保证失败请求也留痕。
     */
    private void handleDecryptFailure(HttpServletRequest request, HttpServletResponse response, BizException e) {
        // 1) 写明文错误响应
        try {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(UTF8.name());
            R<Void> fail = R.fail(e.getErrorCode(), e.getMessage());
            response.getWriter().write(objectMapper.writeValueAsString(fail));
            response.getWriter().flush();
        } catch (Exception ex) {
            log.error("[api-crypto] 写回解密失败响应异常", ex);
        }
        // 2) 自行落一条访问日志（AccessLogFilter 在链内层，此次不会执行）
        try {
            Object identity = request.getAttribute(AccessLogAttributes.IDENTITY);
            AccessLogRecorder recorder = recorderProvider == null ? null : recorderProvider.getIfAvailable();
            if (recorder != null) {
                recorder.record(buildFailureRecord(request, e, identity instanceof AccessIdentity
                        ? (AccessIdentity) identity : null));
            }
        } catch (Exception ex) {
            log.debug("[api-crypto] 解密失败访问日志落库异常，忽略", ex);
        }
    }

    /** 构造解密失败的精简访问日志：失败发生在认证前，身份多为空。 */
    private AccessLogRecord buildFailureRecord(HttpServletRequest request, BizException e, AccessIdentity identity) {
        AccessLogRecord record = new AccessLogRecord();
        record.setTraceId(MDC.get(TraceConstants.TRACE_ID_KEY));
        if (identity != null) {
            record.setUserId(identity.getUserId());
            record.setUsername(identity.getUsername());
            record.setUserType(identity.getUserType());
            record.setTenantId(identity.getTenantId());
            record.setDeviceId(identity.getDeviceId());
        }
        record.setRequestMethod(request.getMethod());
        record.setRequestUri(request.getRequestURI());
        record.setQueryString(AccessLogSanitizer.sanitizeQuery(request.getQueryString(), 1000).getValue());
        String ip = IpUtils.clientIp(request);
        record.setClientIp(ip);
        String ua = request.getHeader("User-Agent");
        record.setUserAgent(AccessLogSanitizer.truncate(ua, 500).getValue());
        record.setHttpStatus(200);
        record.setResultCode(e.getErrorCode().getCode());
        record.setResultMsg(e.getMessage());
        record.setSuccess(Boolean.FALSE);
        record.setErrorMsg(AccessLogSanitizer.sanitizeText(
                e.getClass().getSimpleName() + ": " + e.getMessage(), 1000).getValue());
        LocalDateTime now = LocalDateTime.now();
        record.setBeginTime(now);
        record.setEndTime(now);
        record.setDurationMs(0L);
        return record;
    }

    private HandlerMethod resolveHandlerMethod(HttpServletRequest request) {
        if (handlerMapping == null) {
            return null;
        }
        try {
            HandlerExecutionChain chain = handlerMapping.getHandler(request);
            if (chain != null && chain.getHandler() instanceof HandlerMethod) {
                return (HandlerMethod) chain.getHandler();
            }
        } catch (Exception e) {
            log.debug("[api-crypto] 解析 HandlerMethod 失败，按路径规则裁决: {}", e.getMessage());
        }
        return null;
    }

    private boolean isJsonRequest(HttpServletRequest request) {
        String contentType = request.getContentType();
        if (contentType == null) {
            return false;
        }
        String normalized = contentType.toLowerCase();
        return normalized.contains(MediaType.APPLICATION_JSON_VALUE)
                || normalized.contains("application/json")
                || normalized.contains("+json");
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private byte[] readAll(javax.servlet.ServletInputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private Charset charsetOf(String encoding) {
        if (encoding == null || encoding.isEmpty()) {
            return UTF8;
        }
        try {
            return Charset.forName(encoding);
        } catch (Exception e) {
            return UTF8;
        }
    }

    /** 供自动装配读取默认 order。 */
    public static int order() {
        return FilterOrder.API_CRYPTO;
    }
}
