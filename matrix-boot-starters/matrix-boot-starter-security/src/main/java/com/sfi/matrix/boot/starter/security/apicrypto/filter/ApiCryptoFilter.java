package com.sfi.matrix.boot.starter.security.apicrypto.filter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sfi.matrix.boot.common.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoEnvelope;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.exception.BizException;
import com.sfi.matrix.boot.common.exception.GlobalErrorCode;
import com.sfi.matrix.boot.common.result.R;
import com.sfi.matrix.boot.starter.crypto.CryptoUtils;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoNonceStore;
import com.sfi.matrix.boot.starter.security.filter.CachedBodyRequestWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ContentCachingResponseWrapper;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 接口传输加解密 Filter：只负责加解密，不碰访问日志。
 *
 * <p>顺序：被 AccessLogFilter（外层）包住。请求解密成功后把明文 body 写入
 * {@link AccessLogAttributes#PLAIN_REQUEST_BODY}，响应加密前把明文响应写入
 * {@link AccessLogAttributes#PLAIN_RESPONSE_BODY}——访问日志 Filter 从 attribute 取明文，
 * 不依赖 Filter 嵌套顺序。这样任何到达 Servlet 的请求（含解密失败）都由 AccessLogFilter
 * 统一采集，加解密与日志解耦。</p>
 *
 * <p>处理流程：
 * <ol>
 *   <li>请求侧：RequestMappingHandlerMapping 解析 HandlerMethod → 判定是否加密 → 读外层信封
 *       → 私钥解 key → 对称解 payload → 时间戳/nonce 防重放 → key 存 ApiCryptoContext
 *       → 用明文 body 重建 request 交下游；</li>
 *   <li>响应侧：ContentCachingResponseWrapper 捕获业务写入的明文 → 写明文快照 attribute
 *       → 解析 R → 加密 data → 重写响应字节。</li>
 * </ol>
 *
 * <p>解密失败发生在 DispatcherServlet 之前，ControllerAdvice 够不到，因此本 Filter 自行写回明文
 * {@code R.fail(CRYPTO_ERROR)}，并把异常写入 SYSTEM_EXCEPTION attribute 供访问日志记录。</p>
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

    public ApiCryptoFilter(ApiCryptoModeResolver resolver, ObjectMapper objectMapper,
                           ApiCryptoProperties properties, ApiCryptoNonceStore nonceStore,
                           RequestMappingHandlerMapping handlerMapping) {
        this.resolver = resolver;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.nonceStore = nonceStore;
        this.handlerMapping = handlerMapping;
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
                markFailureAndRespond(request, response, e);
                return;
            } catch (Exception e) {
                log.warn("[api-crypto] 请求解密失败: {}", e.getMessage());
                markFailureAndRespond(request, response,
                        new BizException(GlobalErrorCode.CRYPTO_ERROR, "请求数据解密失败"));
                return;
            }
        }

        ContentCachingResponseWrapper responseWrapper = new ContentCachingResponseWrapper(response);
        try {
            filterChain.doFilter(requestToUse, responseWrapper);
            if (encrypt && ApiCryptoContext.hasSymmetricKey()) {
                encryptResponse(request, responseWrapper, ApiCryptoContext.getSymmetricKey());
            }
        } finally {
            responseWrapper.copyBodyToResponse();
            ApiCryptoContext.clear();
        }
    }

    /** 请求侧解密：信封 → key → payload → 防重放 → 明文 request（明文 body 另写 attribute）。 */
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

        // 5) 用明文 body 重建 request，并把明文快照写入 attribute 供访问日志读取
        byte[] plainBytes = objectMapper.writeValueAsBytes(body);
        request.setAttribute(AccessLogAttributes.PLAIN_REQUEST_BODY, plainBytes);
        return new CachedBodyRequestWrapper(request, plainBytes);
    }

    /**
     * 响应侧加密：读缓存的明文 R → 写明文快照 → 加密 data → 重写。
     *
     * <p>只处理标准 R 结构（有 {@code code} 字段）且 data 非 null 的响应；非 R、data 为空
     * 原样放行。加密的是 data 节点的 JSON 文本，客户端解密后再 JSON.parse 还原业务对象。</p>
     */
    private void encryptResponse(HttpServletRequest request, ContentCachingResponseWrapper wrapper,
                                 String key) throws IOException {
        byte[] content = wrapper.getContentAsByteArray();
        if (content.length == 0) {
            return;
        }
        Charset charset = charsetOf(wrapper.getCharacterEncoding());
        String body = new String(content, charset);
        // 明文快照先写：无论是否标准 R，访问日志都记加密前的原文
        request.setAttribute(AccessLogAttributes.PLAIN_RESPONSE_BODY, body);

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
     * 解密失败：写明文 R.fail 并标记异常。AccessLogFilter（外层）的 finally 仍会执行，
     * 从 SYSTEM_EXCEPTION attribute 读异常、从自身 response wrapper 读明文 R.fail，统一落库。
     */
    private void markFailureAndRespond(HttpServletRequest request, HttpServletResponse response,
                                       BizException e) {
        request.setAttribute(AccessLogAttributes.SYSTEM_EXCEPTION, e);
        try {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(UTF8.name());
            R<Void> fail = R.fail(e.getErrorCode(), e.getMessage());
            String json = objectMapper.writeValueAsString(fail);
            request.setAttribute(AccessLogAttributes.PLAIN_RESPONSE_BODY, json);
            response.getWriter().write(json);
            response.getWriter().flush();
        } catch (Exception ex) {
            log.error("[api-crypto] 写回解密失败响应异常", ex);
        }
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
        return contentType != null && contentType.toLowerCase().contains("json");
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private byte[] readAll(ServletInputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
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
}
