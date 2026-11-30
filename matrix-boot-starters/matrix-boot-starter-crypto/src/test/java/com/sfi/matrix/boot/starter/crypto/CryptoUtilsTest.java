package com.sfi.matrix.boot.starter.crypto;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 通用加解密工具 {@link CryptoUtils} 单测：对称/非对称算法往返、
 * 混合加密（公钥传 key + 对称传 body）、密钥对生成、错误密钥拒绝。
 *
 * @author lianghang
 */
class CryptoUtilsTest {

    private static final String PLAIN = "敏感数据|13800001111|110101199001011234";

    // ---------- 对称 ----------

    @Test
    void aesRoundTrip() {
        String key = CryptoUtils.generateSymmetricKey();
        String cipher = CryptoUtils.encrypt("AES", key, PLAIN);
        assertNotEquals(PLAIN, cipher);
        assertNotEquals(cipher, CryptoUtils.encrypt("AES", key, PLAIN)); // 随机 IV
        assertEquals(PLAIN, CryptoUtils.decrypt("AES", key, cipher));
    }

    @Test
    void sm4RoundTrip() {
        String key = CryptoUtils.generateSymmetricKey();
        String cipher = CryptoUtils.encrypt("SM4", key, PLAIN);
        assertNotEquals(PLAIN, cipher);
        assertEquals(PLAIN, CryptoUtils.decrypt("SM4", key, cipher));
    }

    @Test
    void aesWrongKeyShouldFail() {
        String cipher = CryptoUtils.encrypt("AES", CryptoUtils.generateSymmetricKey(), PLAIN);
        assertThrows(IllegalStateException.class,
                () -> CryptoUtils.decrypt("AES", CryptoUtils.generateSymmetricKey(), cipher));
    }

    // ---------- 非对称 ----------

    @Test
    void rsaRoundTrip() {
        String[] pair = CryptoUtils.generateKeyPair("RSA");
        String cipher = CryptoUtils.asymmetricEncrypt("RSA", pair[1], PLAIN);
        assertNotEquals(PLAIN, cipher);
        assertEquals(PLAIN, CryptoUtils.asymmetricDecrypt("RSA", pair[0], cipher));
    }

    @Test
    void sm2RoundTrip() {
        String[] pair = CryptoUtils.generateKeyPair("SM2");
        String cipher = CryptoUtils.asymmetricEncrypt("SM2", pair[1], PLAIN);
        assertEquals(PLAIN, CryptoUtils.asymmetricDecrypt("SM2", pair[0], cipher));
    }

    // ---------- 混合加密（真实报文场景） ----------

    @Test
    void hybridRsaAes() {
        String[] pair = CryptoUtils.generateKeyPair("RSA");
        String key = CryptoUtils.generateSymmetricKey();
        String encKey = CryptoUtils.asymmetricEncrypt("RSA", pair[1], key);
        String data = CryptoUtils.encrypt("AES", key, PLAIN);

        String decodedKey = CryptoUtils.asymmetricDecrypt("RSA", pair[0], encKey);
        assertEquals(PLAIN, CryptoUtils.decrypt("AES", decodedKey, data));
    }

    @Test
    void hybridSm2Sm4() {
        String[] pair = CryptoUtils.generateKeyPair("SM2");
        String key = CryptoUtils.generateSymmetricKey();
        String encKey = CryptoUtils.asymmetricEncrypt("SM2", pair[1], key);
        String data = CryptoUtils.encrypt("SM4", key, PLAIN);

        String decodedKey = CryptoUtils.asymmetricDecrypt("SM2", pair[0], encKey);
        assertEquals(PLAIN, CryptoUtils.decrypt("SM4", decodedKey, data));
    }

    // ---------- 信封封装 ----------

    @Test
    void wrapUnwrapPayload() {
        String key = CryptoUtils.generateSymmetricKey();
        String bodyJson = "{\"userId\":1001,\"name\":\"张三\"}";
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        try {
            JsonNode body = mapper.readTree(bodyJson);
            String data = CryptoUtils.wrapPayload("AES", key, body);
            JsonNode unwrapped = CryptoUtils.unwrapPayload("AES", key, data);
            assertEquals(body, unwrapped);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
