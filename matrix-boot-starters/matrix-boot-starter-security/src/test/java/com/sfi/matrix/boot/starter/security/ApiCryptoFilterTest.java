package com.sfi.matrix.boot.starter.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sfi.matrix.boot.common.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoEnvelope;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.result.R;
import com.sfi.matrix.boot.starter.crypto.CryptoUtils;
import com.sfi.matrix.boot.starter.security.apicrypto.filter.ApiCryptoFilter;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.servlet.FilterChain;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 加解密 Filter 单测：完整报文往返（客户端构造信封 -> Filter 解密出明文 body ->
 * 业务写入明文 R -> Filter 加密 R.data -> 客户端解密）、篡改/重放拒绝、解密失败明文响应。
 *
 * <p>用 global 模式 + 空排除清单，令所有路径都加密——避免依赖 HandlerMapping 解析注解。</p>
 *
 * @author lianghang
 */
class ApiCryptoFilterTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private ApiCryptoProperties properties;
    private ApiCryptoFilter filter;
    private String privateKey;
    private String publicKey;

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
        properties.setMode(ApiCryptoProperties.Mode.GLOBAL);
        properties.setTimestampWindowSeconds(300);

        ApiCryptoModeResolver resolver = new ApiCryptoModeResolver(properties);
        filter = new ApiCryptoFilter(resolver, mapper, properties, null, null);
    }

    @AfterEach
    void tearDown() {
        ApiCryptoContext.clear();
    }

    /** 模拟客户端：随机 key -> 公钥加密 key -> 构造内层载荷 -> 对称加密 -> 外层信封。 */
    private String buildEnvelope(String key, Object body) throws Exception {
        return buildEnvelope(key, body, System.currentTimeMillis(), key);
    }

    private String buildEnvelope(String key, Object body, long timestamp, String nonce) throws Exception {
        ObjectNode payload = mapper.createObjectNode();
        payload.put("nonce", nonce);
        payload.put("timestamp", timestamp);
        payload.set("body", mapper.valueToTree(body));
        String data = CryptoUtils.encrypt("AES", key, mapper.writeValueAsString(payload));
        String encKey = CryptoUtils.asymmetricEncrypt("RSA", publicKey, key);
        return mapper.writeValueAsString(new ApiCryptoEnvelope(encKey, data));
    }

    /** 执行 Filter：在 chain 里读取解密后的明文 body，并写入明文 R 响应。 */
    private MockHttpServletResponse run(String envelope, String[] capturedPlainBody) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/secured");
        request.setContentType("application/json");
        request.setContent(envelope.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();

        FilterChain chain = new FilterChain() {
            @Override
            public void doFilter(ServletRequest req, ServletResponse resp) {
                try {
                    byte[] buf = new byte[8192];
                    int n = req.getInputStream().read(buf);
                    capturedPlainBody[0] = n < 0 ? "" : new String(buf, 0, n, StandardCharsets.UTF_8);
                    resp.setContentType("application/json");
                    resp.setCharacterEncoding("UTF-8");
                    resp.getWriter().write(mapper.writeValueAsString(R.ok("secret-data")));
                    resp.getWriter().flush();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void requestDecryptsAndResponseEncryptsRoundtrip() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        String[] captured = new String[1];

        MockHttpServletResponse response = run(envelope, captured);

        // 1) 下游读到明文 body
        assertTrue(captured[0].contains("张三"), "下游应读到解密后的明文 body");
        // 2) 响应 R.data 已加密
        String responseJson = response.getContentAsString();
        ObjectNode root = (ObjectNode) mapper.readTree(responseJson);
        assertEquals(0, root.get("code").asInt());
        String cipher = root.get("data").asText();
        assertNotEquals("secret-data", cipher);
        // 3) 客户端用原 key 解密 data（data 是 JSON 文本，带引号）
        String plain = CryptoUtils.decrypt("AES", key, cipher);
        assertEquals("\"secret-data\"", plain);
    }

    @Test
    void plainSnapshotAttributesWrittenForAccessLog() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "李四"));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/secured");
        request.setContentType("application/json");
        request.setContent(envelope.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, resp) -> {
            try {
                req.getInputStream().read(new byte[8192]); // 触发下游读取
                resp.setContentType("application/json");
                resp.getWriter().write(mapper.writeValueAsString(R.ok("payload")));
                resp.getWriter().flush();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        filter.doFilter(request, response, chain);

        // 明文快照写入 attribute，供外层访问日志读取（读到的应是解密后的明文，非密文信封）
        Object plainReq = request.getAttribute(AccessLogAttributes.PLAIN_REQUEST_BODY);
        assertTrue(plainReq instanceof byte[], "应写入明文请求体快照");
        assertTrue(new String((byte[]) plainReq, StandardCharsets.UTF_8).contains("李四"));
        Object plainResp = request.getAttribute(AccessLogAttributes.PLAIN_RESPONSE_BODY);
        assertTrue(plainResp instanceof String, "应写入明文响应快照");
        assertTrue(((String) plainResp).contains("payload"));
    }

    @Test
    void tamperedEnvelopeReturnsCryptoError() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        String envelope = buildEnvelope(key, java.util.Collections.singletonMap("name", "张三"));
        String tampered = envelope.substring(0, envelope.length() - 3) + "AAA\"}";

        MockHttpServletResponse response = run(tampered, new String[1]);

        ObjectNode root = (ObjectNode) mapper.readTree(response.getContentAsString());
        assertNotEquals(0, root.get("code").asInt(), "篡改报文应返回非 0 错误码");
        assertTrue(root.get("message").asText().contains("解密") || root.get("message").asText().contains("ENC"),
                "应返回 CRYPTO_ERROR 明文错误");
    }

    @Test
    void replayNonceRejected() throws Exception {
        String key = CryptoUtils.generateSymmetricKey();
        // 过期时间戳应被拒绝
        String stale = buildEnvelope(key, java.util.Collections.singletonMap("name", "x"),
                System.currentTimeMillis() - 600_000L, key);

        MockHttpServletResponse response = run(stale, new String[1]);

        ObjectNode root = (ObjectNode) mapper.readTree(response.getContentAsString());
        assertNotEquals(0, root.get("code").asInt(), "过期时间戳应被拒绝");
    }
}
