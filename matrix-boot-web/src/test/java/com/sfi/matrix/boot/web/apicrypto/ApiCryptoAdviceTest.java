package com.sfi.matrix.boot.web.apicrypto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sfi.matrix.boot.core.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.core.crypto.CryptoUtils;
import com.sfi.matrix.boot.core.exception.BizException;
import com.sfi.matrix.boot.core.exception.GlobalErrorCode;
import com.sfi.matrix.boot.core.result.R;
import com.sfi.matrix.boot.web.apicrypto.annotation.ApiCrypto;
import com.sfi.matrix.boot.web.apicrypto.support.ApiCryptoModeResolver;
import com.sfi.matrix.boot.web.response.ApiRequestAdvice;
import com.sfi.matrix.boot.web.response.ApiResponseAdvice;
import com.sfi.matrix.boot.web.response.ResponseWrapProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 加解密 Advice 单测：结构沿用 ce446d0 之前的历史 ApiCryptoAdviceTest（对齐开源通行结构），
 * 包名适配 core/web 三层。覆盖 annotation 模式（@ApiCrypto）——这正是 Filter 方案下失效、
 * 从未被真实测试的场景。
 *
 * <p>完整报文往返（客户端构造信封 -> 请求解密取 body -> 响应加密 R.data -> 客户端解密）、
 * 篡改/重放拒绝、豁免与非 R 放行，外加本次新增的明文快照 attribute 断言。</p>
 *
 * @author lianghang
 */
class ApiCryptoAdviceTest {

    static class SampleController {
        @ApiCrypto
        public R<String> secured(String body) {
            return R.ok(body);
        }

        public R<String> plain(String body) {
            return R.ok(body);
        }
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private ApiCryptoProperties properties;
    private ApiCryptoModeResolver resolver;
    private String privateKey;
    private String publicKey;
    private ApiRequestAdvice requestAdvice;
    private ApiResponseAdvice responseAdvice;

    @BeforeEach
    void setUp() {
        String[] pair = CryptoUtils.generateKeyPair("RSA");
        privateKey = pair[0];
        publicKey = pair[1];

        properties = new ApiCryptoProperties();
        properties.setEnabled(true);
        properties.setAsymmetric("RSA");
        properties.setSymmetric("AES");
        properties.setPrivateKey(privateKey);
        properties.setMode(ApiCryptoProperties.Mode.ANNOTATION);
        resolver = new ApiCryptoModeResolver(properties);

        // nonceStore 传 null：本测试不覆盖 Redis 去重（由集成层保证）
        requestAdvice = new ApiRequestAdvice(resolver, mapper, properties, null);
        ObjectProvider<ApiCryptoProperties> cryptoProvider = new ObjectProvider<ApiCryptoProperties>() {
            @Override
            public ApiCryptoProperties getObject() {
                return properties;
            }
            @Override
            public ApiCryptoProperties getObject(Object... args) {
                return properties;
            }
            @Override
            public ApiCryptoProperties getIfAvailable() {
                return properties;
            }
            @Override
            public ApiCryptoProperties getIfUnique() {
                return properties;
            }
        };
        ResponseWrapProperties wrapProperties = new ResponseWrapProperties();
        wrapProperties.setEnabled(true);
        responseAdvice = new ApiResponseAdvice(mapper, wrapProperties, cryptoProvider);

        // Advice 写明文快照依赖 RequestContextHolder，测试内挂一个 mock request
        RequestContextHolder.setRequestAttributes(
                new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @AfterEach
    void tearDown() {
        ApiCryptoContext.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    private MethodParameter securedParam() throws NoSuchMethodException {
        Method m = SampleController.class.getMethod("secured", String.class);
        return new MethodParameter(m, 0);
    }

    private MethodParameter securedReturn() throws NoSuchMethodException {
        Method m = SampleController.class.getMethod("secured", String.class);
        return new MethodParameter(m, -1);
    }

    /** 模拟客户端：随机 key -> 公钥加密 key -> 构造内层载荷 -> 对称加密 -> 外层信封。 */
    private String buildEnvelope(String key, Object body) throws Exception {
        return buildEnvelope(key, body, System.currentTimeMillis());
    }

    private String buildEnvelope(String key, Object body, long timestamp) throws Exception {
        ObjectNode payload = mapper.createObjectNode();
        payload.put("nonce", key);
        payload.put("timestamp", timestamp);
        payload.set("body", mapper.valueToTree(body));
        String data = CryptoUtils.encrypt("AES", key, mapper.writeValueAsString(payload));
        String encKey = CryptoUtils.asymmetricEncrypt("RSA", publicKey, key);
        return mapper.writeValueAsString(new ApiCryptoEnvelope(encKey, data));
    }

    /** annotation 模式：只有标 @ApiCrypto 的方法加密，未标注的不加密。 */
    @Test
    void supportsOnlyAnnotated() throws Exception {
        assertTrue(requestAdvice.supports(securedParam(), String.class, MappingJackson2HttpMessageConverter.class));
        Method plain = SampleController.class.getMethod("plain", String.class);
        assertTrue(!requestAdvice.supports(new MethodParameter(plain, 0), String.class,
                MappingJackson2HttpMessageConverter.class));
    }

    /** 开关关闭：supports 直接返回 false，不打标、不解密（开关只控制行为，不影响 Bean 装配）。 */
    @Test
    void disabledModeDoesNotIntercept() throws Exception {
        properties.setEnabled(false);
        assertNotEquals(true, requestAdvice.supports(securedParam(), String.class,
                MappingJackson2HttpMessageConverter.class));
        assertTrue(!ApiCryptoContext.isActive());
    }

    /** 请求解密：密文信封还原成明文 body，对称 key 存入上下文；并写入明文快照。 */
    @Test
    void requestDecryptsToBodyAndWritesPlainSnapshot() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        MockHttpInputMessage input = new MockHttpInputMessage(envelope.getBytes(StandardCharsets.UTF_8));

        HttpInputMessage decrypted = requestAdvice.beforeBodyRead(input, securedParam(), String.class,
                MappingJackson2HttpMessageConverter.class);
        String bodyJson = new String(readAll(decrypted.getBody()), StandardCharsets.UTF_8);
        assertTrue(bodyJson.contains("张三"));
        assertEquals(key, ApiCryptoContext.getSymmetricKey());

        // 明文快照写入 attribute，供 AccessLogFilter 读取
        Object snapshot = currentRequest().getAttribute(AccessLogAttributes.PLAIN_REQUEST_BODY);
        assertInstanceOf(byte[].class, snapshot);
        assertTrue(new String((byte[]) snapshot, StandardCharsets.UTF_8).contains("张三"));
    }

    /** 响应加密往返：R.data 变密文，客户端用原 key 解出脱敏后 JSON；并写入明文快照。 */
    @Test
    void responseEncryptsDataAndRoundtrip() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        // 请求侧 supports 命中即打标，响应侧据此加密
        requestAdvice.supports(securedParam(), String.class, MappingJackson2HttpMessageConverter.class);
        requestAdvice.beforeBodyRead(new MockHttpInputMessage(envelope.getBytes(StandardCharsets.UTF_8)),
                securedParam(), String.class, MappingJackson2HttpMessageConverter.class);

        R<String> body = R.ok("secret-data");
        Object result = responseAdvice.beforeBodyWrite(body, securedReturn(),
                MediaType.APPLICATION_JSON, MappingJackson2HttpMessageConverter.class, null, null);
        assertInstanceOf(R.class, result);
        R<?> encrypted = (R<?>) result;
        assertEquals(0, encrypted.getCode());
        assertNotEquals("secret-data", encrypted.getData());

        String plain = CryptoUtils.decrypt("AES", key, (String) encrypted.getData());
        assertEquals("\"secret-data\"", plain);

        // 明文快照（加密前）写入 attribute：必须是完整 R JSON（含 code），供访问日志解析业务码
        Object snapshot = currentRequest().getAttribute(AccessLogAttributes.PLAIN_RESPONSE_BODY);
        assertInstanceOf(String.class, snapshot);
        JsonNode snapshotJson = mapper.readTree((String) snapshot);
        assertEquals(0, snapshotJson.path("code").asInt());
        assertEquals("secret-data", snapshotJson.path("data").asText());
    }

    /** 篡改报文拒绝。 */
    @Test
    void tamperedEnvelopeRejected() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        String tampered = envelope.substring(0, envelope.length() - 3) + "AAA\"}";
        MockHttpInputMessage input = new MockHttpInputMessage(tampered.getBytes(StandardCharsets.UTF_8));
        assertThrows(Exception.class, () -> requestAdvice.beforeBodyRead(input, securedParam(), String.class,
                MappingJackson2HttpMessageConverter.class));
    }

    /** 过期时间戳（重放）拒绝。 */
    @Test
    void staleTimestampRejected() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "x"),
                System.currentTimeMillis() - 600_000L);
        MockHttpInputMessage input = new MockHttpInputMessage(envelope.getBytes(StandardCharsets.UTF_8));
        assertThrows(Exception.class, () -> requestAdvice.beforeBodyRead(input, securedParam(), String.class,
                MappingJackson2HttpMessageConverter.class));
    }

    /** 未打标的非 R 响应：包装为 R 但不加密。 */
    @Test
    void nonRBodyWrappedButNotEncrypted() throws Exception {
        ApiCryptoContext.clear();
        Object result = responseAdvice.beforeBodyWrite("plain string", securedReturn(),
                MediaType.APPLICATION_JSON, MappingJackson2HttpMessageConverter.class, null, null);
        assertInstanceOf(R.class, result);
        assertEquals("plain string", ((R<?>) result).getData());
    }

    /** 需要加密但 key 丢失：报错，不返回明文。 */
    @Test
    void keyMissingThrows() throws Exception {
        ApiCryptoContext.clear();
        ApiCryptoContext.markActive();
        R<String> body = R.ok("secret-data");
        assertThrows(BizException.class, () -> responseAdvice.beforeBodyWrite(body, securedReturn(),
                MediaType.APPLICATION_JSON, MappingJackson2HttpMessageConverter.class, null, null));
        assertEquals("secret-data", body.getData());
    }

    /** 打了标记但 data 为 null（失败响应）：不加密、不报错。 */
    @Test
    void nullDataSkipsEncryption() throws Exception {
        ApiCryptoContext.clear();
        ApiCryptoContext.markActive();
        R<String> body = R.fail(GlobalErrorCode.CRYPTO_ERROR);
        Object result = responseAdvice.beforeBodyWrite(body, securedReturn(),
                MediaType.APPLICATION_JSON, MappingJackson2HttpMessageConverter.class, null, null);
        assertInstanceOf(R.class, result);
        assertEquals(null, ((R<?>) result).getData());
    }

    private MockHttpServletRequest currentRequest() {
        return (MockHttpServletRequest) ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes())
                .getRequest();
    }

    private byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
