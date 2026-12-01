package com.sfi.matrix.boot.web.apicrypto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.core.crypto.CryptoUtils;
import com.sfi.matrix.boot.core.result.R;
import com.sfi.matrix.boot.web.apicrypto.annotation.ApiCrypto;
import com.sfi.matrix.boot.web.apicrypto.config.ApiCryptoAutoConfiguration;
import com.sfi.matrix.boot.web.response.ApiResponseAdvice;
import com.sfi.matrix.boot.web.response.ResponseWrapProperties;
import org.springframework.context.annotation.Bean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 接口加解密端到端测试：真实走 Spring MVC 的 RequestBodyAdvice/ResponseBodyAdvice 链路，
 * 验证客户端加密信封到了 Controller 后被还原成 DTO / List / Map，字段逐字节正确（含中文），
 * 响应 R.data 被加密且客户端用原 key 可解密。
 *
 * <p>这正是之前 Filter 方案下"只测 Advice 内部字节流、没测 Controller 入参绑定"的缺口——
 * 本测试用 @WebMvcTest 切片装配真实 MVC 栈，覆盖入参绑定的最后一公里。</p>
 *
 * @author lianghang
 */
@WebMvcTest(controllers = ApiCryptoEndToEndTest.EchoController.class, properties = {
        "spring.autoconfigure.exclude="
                + "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration,"
                + "com.sfi.matrix.boot.web.security.config.MatrixSecurityAutoConfiguration,"
                + "com.sfi.matrix.boot.web.security.token.config.TokenAutoConfiguration"
})
class ApiCryptoEndToEndTest {

    /** 测试期生成一次 RSA 密钥对，私钥给服务端、公钥给客户端构造信封。 */
    private static final String[] KEY_PAIR = CryptoUtils.generateKeyPair("RSA");
    private static final String PRIVATE_KEY = KEY_PAIR[0];
    private static final String PUBLIC_KEY = KEY_PAIR[1];

    @SpringBootConfiguration
    @org.springframework.context.annotation.Import({EchoController.class, ApiResponseAdvice.class})
    @ImportAutoConfiguration(ApiCryptoAutoConfiguration.class)
    static class TestBoot {
        @Bean
        ResponseWrapProperties responseWrapProperties() {
            return new ResponseWrapProperties();
        }
    }

    static class Dto {
        public String name;
        public int age;
        @com.sfi.matrix.boot.core.desensitize.annotation.MobileDesensitize
        public String phone;

        public Dto() {
        }

        public Dto(String name, int age) {
            this.name = name;
            this.age = age;
        }
    }

    /** 回显 Controller：三种参数类型都标 @ApiCrypto，把收到的对象原样放回 R.data。 */
    @RestController
    static class EchoController {
        @ApiCrypto
        @PostMapping("/echo/dto")
        public R<Dto> dto(@RequestBody Dto body) {
            return R.ok(body);
        }

        @ApiCrypto
        @PostMapping("/echo/list")
        public R<List<Dto>> list(@RequestBody List<Dto> body) {
            return R.ok(body);
        }

        @ApiCrypto
        @PostMapping("/echo/map")
        public R<Map<String, Object>> map(@RequestBody Map<String, Object> body) {
            return R.ok(body);
        }
    }

    @DynamicPropertySource
    static void cryptoProps(DynamicPropertyRegistry registry) {
        registry.add("matrix-boot.api-crypto.enabled", () -> "true");
        registry.add("matrix-boot.api-crypto.mode", () -> "annotation");
        registry.add("matrix-boot.api-crypto.private-key", () -> PRIVATE_KEY);
        registry.add("matrix-boot.api-crypto.symmetric", () -> "AES");
        registry.add("matrix-boot.api-crypto.asymmetric", () -> "RSA");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    /** 模拟客户端：构造加密信封 {encKey, data}，data 内含 {nonce, timestamp, body}。 */
    private String envelope(Object body) throws Exception {
        // 客户端用纯净 mapper（不经服务端脱敏序列化器），保证发送的是原始值
        ObjectMapper clientMapper = new ObjectMapper();
        String key = CryptoUtils.generateSymmetricKey();
        com.fasterxml.jackson.databind.node.ObjectNode payload = clientMapper.createObjectNode();
        payload.put("nonce", key);
        payload.put("timestamp", System.currentTimeMillis());
        payload.set("body", clientMapper.valueToTree(body));
        String data = CryptoUtils.encrypt("AES", key, objectMapper.writeValueAsString(payload));
        String encKey = CryptoUtils.asymmetricEncrypt("RSA", PUBLIC_KEY, key);
        // 返回信封 + 本次对称 key，供解密响应
        return objectMapper.writeValueAsString(new ApiCryptoEnvelope(encKey, data)) + "\n" + key;
    }

    /** 发送加密请求，返回解密后的响应 data（JsonNode）。 */
    private JsonNode call(String url, Object body) throws Exception {
        String built = envelope(body);
        int split = built.lastIndexOf('\n');
        String requestJson = built.substring(0, split);
        String key = built.substring(split + 1);

        MvcResult result = mockMvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding("UTF-8")
                        .content(requestJson.getBytes(StandardCharsets.UTF_8)))
                .andReturn();
        String responseJson = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode root = objectMapper.readTree(responseJson);
        assertEquals(0, root.path("code").asInt(), "响应码应为 0，实际: " + responseJson);
        String dataCipher = root.path("data").asText();
        String dataPlain = CryptoUtils.decrypt("AES", key, dataCipher);
        return objectMapper.readTree(dataPlain);
    }

    @Test
    void dtoBoundCorrectlyAndDesensitizeOnEncryptedResponse() throws Exception {
        Dto in = new Dto("张三", 28);
        in.phone = "13812341234";
        JsonNode data = call("/echo/dto", in);
        assertEquals("张三", data.path("name").asText());
        assertEquals(28, data.path("age").asInt());
        // 加密+脱敏组合：响应的 data 虽被加密，但解密后手机号字段应是脱敏值
        assertEquals("138****1234", data.path("phone").asText());
    }

    @Test
    void listBoundCorrectly() throws Exception {
        JsonNode data = call("/echo/list", Arrays.asList(new Dto("李四", 30), new Dto("王五", 41)));
        assertEquals(2, data.size());
        assertEquals("李四", data.get(0).path("name").asText());
        assertEquals(30, data.get(0).path("age").asInt());
        assertEquals("王五", data.get(1).path("name").asText());
        assertEquals(41, data.get(1).path("age").asInt());
    }

    @Test
    void mapBoundCorrectly() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "赵六");
        body.put("city", "北京");
        body.put("count", 7);
        JsonNode data = call("/echo/map", body);
        assertEquals("赵六", data.path("name").asText());
        assertEquals("北京", data.path("city").asText());
        assertEquals(7, data.path("count").asInt());
    }
}
