package com.sfi.matrix.boot.starter.crypto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sfi.matrix.boot.common.apicrypto.AsymmetricCipher;
import com.sfi.matrix.boot.common.util.JsonUtils;

import java.security.SecureRandom;
import java.security.KeyPair;
import java.util.Base64;

/**
 * 通用加解密静态工具：框架内部（接口传输 Advice）与业务代码共用同一套算法能力。
 *
 * <p>定位：无状态的算法入口。算法类型与密钥由调用方按场景传入，不绑定某份配置、
 * 不依赖 Spring 容器——业务中任何需要加解密的地方（构造第三方报文、解密外部数据、
 * 字段级手工处理）都能直接调用，无需注入 Bean。</p>
 *
 * <p>算法参数大小写不敏感：对称 {@code AES}（AES-128-CBC）/ {@code SM4}（SM4-CBC），
 * 非对称 {@code RSA}（RSA-2048）/ {@code SM2}（国密 sm2p256v1）。密文均为
 * {@code Base64(IV || 密文)}，IV 内部随机生成并拼接，调用方零感知。</p>
 *
 * <p>典型用法：</p>
 * <pre>
 * String key = CryptoUtils.generateSymmetricKey();          // 随机对称 key
 * String cipher = CryptoUtils.encrypt("AES", key, json);    // 对称加密
 * String plain = CryptoUtils.decrypt("AES", key, cipher);   // 对称解密
 * String enc = CryptoUtils.asymmetricEncrypt("RSA", pubB64, key);  // 公钥加密 key
 * String[] pair = CryptoUtils.generateKeyPair("SM2");       // 线下生成密钥对
 * </pre>
 *
 * @author lianghang
 */
public final class CryptoUtils {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SYMMETRIC_KEY_BYTES = 16;

    private CryptoUtils() {
    }

    // ---------- 对称加密（动态 key） ----------

    /** 随机生成对称 key（16 字节 Base64，AES-128 与 SM4 通用）。 */
    public static String generateSymmetricKey() {
        byte[] key = new byte[SYMMETRIC_KEY_BYTES];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    /** 对称加密：algorithm（AES/SM4）+ key + 明文 -> Base64 密文（内含 IV）。 */
    public static String encrypt(String algorithm, String key, String plaintext) {
        return transport(algorithm).encrypt(key, plaintext);
    }

    /** 对称解密：algorithm（AES/SM4）+ key + 密文 -> 明文。 */
    public static String decrypt(String algorithm, String key, String ciphertext) {
        return transport(algorithm).decrypt(key, ciphertext);
    }

    // ---------- 非对称加密 ----------

    /** 公钥加密：algorithm（RSA/SM2）+ 公钥 Base64 + 明文 -> Base64 密文。 */
    public static String asymmetricEncrypt(String algorithm, String base64PublicKey, String plaintext) {
        if ("SM2".equalsIgnoreCase(algorithm)) {
            return Sm2AsymmetricCipher.encryptWithPublicKey(
                    new Sm2AsymmetricCipher().loadPublicKey(base64PublicKey), plaintext);
        }
        return RsaAsymmetricCipher.encryptWithPublicKey(
                new RsaAsymmetricCipher().loadPublicKey(base64PublicKey), plaintext);
    }

    /** 私钥解密：algorithm（RSA/SM2）+ 私钥 Base64 + 密文 -> 明文。 */
    public static String asymmetricDecrypt(String algorithm, String base64PrivateKey, String ciphertext) {
        if ("SM2".equalsIgnoreCase(algorithm)) {
            return Sm2AsymmetricCipher.decryptWithPrivateKey(
                    new Sm2AsymmetricCipher().loadPrivateKey(base64PrivateKey), ciphertext);
        }
        return RsaAsymmetricCipher.decryptWithPrivateKey(
                new RsaAsymmetricCipher().loadPrivateKey(base64PrivateKey), ciphertext);
    }

    // ---------- 密钥对生成/导出 ----------

    /** 生成密钥对，返回 [私钥, 公钥] 的 Base64 文本（PKCS#8 / X.509 去头尾）。 */
    public static String[] generateKeyPair(String algorithm) {
        AsymmetricCipher cipher = "SM2".equalsIgnoreCase(algorithm)
                ? new Sm2AsymmetricCipher() : new RsaAsymmetricCipher();
        KeyPair keyPair = cipher.generateKeyPair();
        return cipher.toBase64(keyPair);
    }

    // ---------- 报文信封封装 ----------

    /**
     * 封装内层载荷：{@code {"nonce": key, "timestamp": now, "body": <业务对象 JSON>}}，
     * 再用对称 key 加密成 data 密文。构造加密请求/响应时可复用。
     */
    public static String wrapPayload(String algorithm, String key, Object body) {
        try {
            ObjectMapper mapper = JsonUtils.getObjectMapper();
            ObjectNode envelope = mapper.createObjectNode();
            envelope.put("nonce", key);
            envelope.put("timestamp", System.currentTimeMillis());
            envelope.set("body", mapper.valueToTree(body));
            return encrypt(algorithm, key, mapper.writeValueAsString(envelope));
        } catch (Exception e) {
            throw new IllegalStateException("封装加密载荷失败", e);
        }
    }

    /**
     * 解封内层载荷：解密 data -> 解析 nonce/timestamp/body，返回 body 节点。
     * 只做解密与解析，防重放校验由调用方（请求链路）负责。
     */
    public static JsonNode unwrapPayload(String algorithm, String key, String data) {
        try {
            String json = decrypt(algorithm, key, data);
            return JsonUtils.getObjectMapper().readTree(json).get("body");
        } catch (Exception e) {
            throw new IllegalStateException("解封加密载荷失败（密钥不一致或密文损坏）", e);
        }
    }

    // ---------- 内部选择 ----------

    private static com.sfi.matrix.boot.common.apicrypto.TransportCipher transport(String algorithm) {
        return "SM4".equalsIgnoreCase(algorithm)
                ? new Sm4CbcTransportCipher()
                : new AesCbcTransportCipher();
    }
}
