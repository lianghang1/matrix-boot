package com.sfi.matrix.boot.web.response;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.core.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.core.crypto.CryptoUtils;
import com.sfi.matrix.boot.core.exception.BizException;
import com.sfi.matrix.boot.core.exception.GlobalErrorCode;
import com.sfi.matrix.boot.web.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.web.apicrypto.ApiCryptoEnvelope;
import com.sfi.matrix.boot.web.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.web.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.web.apicrypto.support.ApiCryptoNonceStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import javax.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

/**
 * 请求体解密 Advice：需要加密的接口，把外层信封 {@code {encKey, data}} 还原成业务 body。
 *
 * <p>判定走 {@link MethodParameter}（Spring MVC 已解析好的方法注解，零偏差），由
 * {@link ApiCryptoModeResolver} 先确认 JSON converter 再判注解 / global 模式。
 * 加解密开关 {@code matrix-boot.api-crypto.enabled} 在 {@link #supports} 内判断，
 * 关闭时本 Advice 不介入任何请求，但 Bean 本身无条件装配——开关只控制行为，不影响启动。</p>
 *
 * <p>流程：读信封 -> 私钥解 encKey 得对称 key -> 用 key 解 data 得内层载荷
 * （nonce/timestamp/body）-> 校验时间戳窗口与 nonce 去重 -> key 存入请求上下文
 * （供响应加密复用）-> 用 body 重建 UTF-8 输入流交 Jackson 反序列化成 DTO/List/Map。</p>
 *
 * <p>任何一步失败（密文坏、密钥不符、重放、时间戳越界）统一抛 {@code BizException(CRYPTO_ERROR)}，
 * 由全局异常处理器返回明文 {@code R.fail()}——绝不静默降级把密文当明文交业务。
 * 解密成功后把明文 body 写入 request attribute，供最外层访问日志采集明文快照。</p>
 *
 * @author lianghang
 */
@ControllerAdvice
public class ApiRequestAdvice extends RequestBodyAdviceAdapter {

    private static final Logger log = LoggerFactory.getLogger(ApiRequestAdvice.class);

    private final ApiCryptoModeResolver resolver;
    private final ObjectMapper objectMapper;
    private final ApiCryptoProperties properties;
    private final ApiCryptoNonceStore nonceStore;

    /**
     * nonceStore 声明为 ObjectProvider：它本就是可选依赖（无 Redis 时防重放退化为时间戳窗口）。
     * 缺席时不会导致启动失败。
     */
    public ApiRequestAdvice(ApiCryptoModeResolver resolver, ObjectMapper objectMapper,
                            ApiCryptoProperties properties,
                            org.springframework.beans.factory.ObjectProvider<ApiCryptoNonceStore> nonceStore) {
        this.resolver = resolver;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.nonceStore = nonceStore == null ? null : nonceStore.getIfAvailable();
    }

    @Override
    public boolean supports(MethodParameter methodParameter, Type targetType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        // 开关在内部判断：关闭时不打标、不解密；Bean 装配与开关解耦，不受影响。
        if (!properties.isEnabled()) {
            return false;
        }
        // RequestBodyAdvice 只在 @RequestBody（POST/PUT/PATCH + JSON）时触发；
        // resolver 内部先判 JSON converter 再判 global / 注解，GET / form / multipart 不进这里。
        // 命中即打标，供响应侧据此加密；打标幂等，重复调用无副作用。
        boolean hit = resolver.shouldEncrypt(methodParameter, converterType);
        if (hit) {
            ApiCryptoContext.markActive();
        }
        return hit;
    }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage inputMessage, MethodParameter parameter,
                                           Type targetType,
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

            // 5) 用 body 重建输入流（JSON 固定 UTF-8，与 objectMapper.writeValueAsBytes 一致）
            byte[] plainBytes = objectMapper.writeValueAsBytes(body);

            // 6) 明文快照写入 request attribute，供 AccessLogFilter 读取
            writePlainRequestSnapshot(plainBytes);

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

    /** 明文请求体快照：AccessLogFilter 在 finally 从 request attribute 读取。 */
    private void writePlainRequestSnapshot(byte[] plainBytes) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes) {
            HttpServletRequest request = ((ServletRequestAttributes) attrs).getRequest();
            request.setAttribute(AccessLogAttributes.PLAIN_REQUEST_BODY, plainBytes);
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
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
