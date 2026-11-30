package com.sfi.matrix.boot.starter.security.apicrypto.advice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoEnvelope;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.exception.BizException;
import com.sfi.matrix.boot.starter.crypto.CryptoUtils;
import com.sfi.matrix.boot.common.exception.GlobalErrorCode;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoNonceStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 请求体解密 Advice：需要加密的接口，把外层信封 {@code {encKey, data}} 还原成业务 body。
 *
 * <p>流程：读信封 -> 私钥解 encKey 得对称 key -> 用 key 解 data 得内层载荷
 * （nonce/timestamp/body）-> 校验时间戳窗口与 nonce 去重 -> key 存入请求上下文
 * （供响应加密复用）-> 用 body 重建输入流交 Jackson 反序列化成 DTO。</p>
 *
 * <p>任何一步失败（密文坏、密钥不符、重放、时间戳越界）统一抛 {@code BizException(CRYPTO_ERROR)}，
 * 由全局异常处理器返回明文 {@code R.fail()}——绝不静默降级把密文当明文交业务。</p>
 *
 * @author lianghang
 */
@ControllerAdvice
public class ApiCryptoRequestBodyAdvice extends RequestBodyAdviceAdapter {

    private static final Logger log = LoggerFactory.getLogger(ApiCryptoRequestBodyAdvice.class);

    private final ApiCryptoModeResolver resolver;
    private final ObjectMapper objectMapper;
    private final ApiCryptoProperties properties;
    private final ApiCryptoNonceStore nonceStore;

    public ApiCryptoRequestBodyAdvice(ApiCryptoModeResolver resolver, ObjectMapper objectMapper,
                                      ApiCryptoProperties properties, ApiCryptoNonceStore nonceStore) {
        this.resolver = resolver;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.nonceStore = nonceStore;
    }

    @Override
    public boolean supports(MethodParameter methodParameter, java.lang.reflect.Type targetType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return resolver.shouldEncrypt(methodParameter, converterType);
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage inputMessage, MethodParameter parameter,
                                           java.lang.reflect.Type targetType,
                                           Class<? extends HttpMessageConverter<?>> converterType)
            throws IOException {
        try {
            byte[] raw = readAll(inputMessage.getBody());
            String json = new String(raw, StandardCharsets.UTF_8);
            ApiCryptoEnvelope envelope = objectMapper.readValue(json, ApiCryptoEnvelope.class);
            if (envelope == null || isBlank(envelope.getEncKey()) || isBlank(envelope.getData())) {
                throw new BizException(GlobalErrorCode.CRYPTO_ERROR, "加密报文缺少 encKey 或 data");
            }

            // 1) 私钥解出对称 key
            String key = CryptoUtils.asymmetricDecrypt(
                    properties.getAsymmetric(), properties.getPrivateKey(), envelope.getEncKey());

            // 2) 对称 key 解出内层载荷（nonce/timestamp/body），一次解密
            String payloadJson = CryptoUtils.decrypt(properties.getSymmetric(), key, envelope.getData());
            JsonNode payload = objectMapper.readTree(payloadJson);
            JsonNode body = payload.get("body");
            if (body == null || body.isNull()) {
                throw new BizException(GlobalErrorCode.CRYPTO_ERROR, "加密报文缺少 body");
            }

            // 3) 防重放：时间戳窗口 + nonce 去重
            validateReplay(payload);

            // 4) key 存入上下文，供响应加密复用
            ApiCryptoContext.setSymmetricKey(key);

            // 5) 用 body 重建输入流
            byte[] plainBytes = objectMapper.writeValueAsBytes(body);
            return new HttpInputMessage() {
                @Override
                public InputStream getBody() {
                    return new ByteArrayInputStream(plainBytes);
                }

                @Override
                public HttpHeaders getHeaders() {
                    return inputMessage.getHeaders();
                }
            };
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[api-crypto] 请求解密失败: {}", e.getMessage());
            throw new BizException(GlobalErrorCode.CRYPTO_ERROR, "请求数据解密失败");
        }
    }

    /** 校验内层载荷的时间戳窗口与 nonce 去重。 */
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

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
