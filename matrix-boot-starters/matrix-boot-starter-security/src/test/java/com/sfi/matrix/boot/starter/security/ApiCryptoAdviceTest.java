package com.sfi.matrix.boot.starter.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoEnvelope;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.result.R;
import com.sfi.matrix.boot.starter.crypto.CryptoUtils;
import com.sfi.matrix.boot.starter.security.apicrypto.advice.ApiCryptoRequestBodyAdvice;
import com.sfi.matrix.boot.starter.security.apicrypto.advice.ApiCryptoResponseBodyAdvice;
import com.sfi.matrix.boot.starter.security.apicrypto.annotation.ApiCrypto;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.http.MockHttpInputMessage;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 加解密 Advice 单测：完整报文往返（客户端构造信封 -> 请求解密取 body ->
 * 响应加密 R.data -> 客户端解密）、篡改/重放拒绝、豁免与非 R 放行。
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
    private ApiCryptoRequestBodyAdvice requestAdvice;
    private ApiCryptoResponseBodyAdvice responseAdvice;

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
        requestAdvice = new ApiCryptoRequestBodyAdvice(resolver, mapper, properties, null);
        responseAdvice = new ApiCryptoResponseBodyAdvice(resolver, mapper, properties);
    }

    @AfterEach
    void tearDown() {
        ApiCryptoContext.clear();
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
        ObjectNode payload = mapper.createObjectNode();
        payload.put("nonce", key);
        payload.put("timestamp", System.currentTimeMillis());
        payload.set("body", mapper.valueToTree(body));
        String data = CryptoUtils.encrypt("AES", key, mapper.writeValueAsString(payload));
        String encKey = CryptoUtils.asymmetricEncrypt("RSA", publicKey, key);
        return mapper.writeValueAsString(new ApiCryptoEnvelope(encKey, data));
    }

    @Test
    void supportsOnlyAnnotated() throws Exception {
        assertTrue(requestAdvice.supports(securedParam(), String.class, MappingJackson2HttpMessageConverter.class));
        Method plain = SampleController.class.getMethod("plain", String.class);
        assertTrue(!requestAdvice.supports(new MethodParameter(plain, 0), String.class,
                MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void requestDecryptsToBody() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        MockHttpInputMessage input = new MockHttpInputMessage(envelope.getBytes(StandardCharsets.UTF_8));

        HttpInputMessage decrypted = requestAdvice.beforeBodyRead(input, securedParam(), String.class,
                MappingJackson2HttpMessageConverter.class);
        String bodyJson = new String(readAll(decrypted.getBody()), StandardCharsets.UTF_8);
        assertTrue(bodyJson.contains("张三"));
        assertEquals(key, ApiCryptoContext.getSymmetricKey());
    }

    @Test
    void responseEncryptsDataAndRoundtrip() throws Exception {
        // 先走请求解密让 context 里有 key
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        requestAdvice.beforeBodyRead(new MockHttpInputMessage(envelope.getBytes(StandardCharsets.UTF_8)),
                securedParam(), String.class, MappingJackson2HttpMessageConverter.class);

        R<String> body = R.ok("secret-data");
        Object result = responseAdvice.beforeBodyWrite(body, securedReturn(),
                MediaType.APPLICATION_JSON, MappingJackson2HttpMessageConverter.class, null, null);
        assertTrue(result instanceof R);
        R<?> encrypted = (R<?>) result;
        assertEquals(0, encrypted.getCode());
        assertNotEquals("secret-data", encrypted.getData());

        // 客户端用原 key 解密 data（dataJson 是 JSON 字符串，带引号）
        String plain = CryptoUtils.decrypt("AES", key, (String) encrypted.getData());
        assertEquals("\"secret-data\"", plain);
    }

    @Test
    void tamperedEnvelopeRejected() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        // 篡改 data 最后一个字符
        String tampered = envelope.substring(0, envelope.length() - 3) + "AAA\"}";
        MockHttpInputMessage input = new MockHttpInputMessage(tampered.getBytes(StandardCharsets.UTF_8));
        assertThrows(Exception.class, () -> requestAdvice.beforeBodyRead(input, securedParam(), String.class,
                MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void nonRBodyPassthrough() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        ApiCryptoContext.setSymmetricKey(key);
        Object result = responseAdvice.beforeBodyWrite("plain string", securedReturn(),
                MediaType.TEXT_PLAIN, StringHttpMessageConverter.class, null, null);
        assertEquals("plain string", result);
    }

    private byte[] readAll(java.io.InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
