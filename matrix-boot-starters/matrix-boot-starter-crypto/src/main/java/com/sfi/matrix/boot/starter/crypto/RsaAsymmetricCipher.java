package com.sfi.matrix.boot.starter.crypto;

import com.sfi.matrix.boot.common.apicrypto.AsymmetricCipher;

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * RSA 非对称传输实现：公钥加密对称 key，私钥解密（RSA-2048 / PKCS1Padding）。
 *
 * <p>服务端只配置私钥（Base64 PKCS#8，环境变量注入）；公钥由私钥反推得到，
 * 供本类自测与线下分发。客户端持公钥自行加密对称 key，公钥公开不构成泄露。</p>
 *
 * @author lianghang
 */
public class RsaAsymmetricCipher implements AsymmetricCipher {

    private static final String ALGORITHM = "RSA";
    private static final String CIPHER = "RSA/ECB/PKCS1Padding";
    private static final int KEY_SIZE = 2048;

    private final PrivateKey privateKey;
    private final PublicKey publicKey;

    /** 无参构造：仅供线下生成密钥对/导出，不加载私钥，不能用于加解密。 */
    public RsaAsymmetricCipher() {
        this.privateKey = null;
        this.publicKey = null;
    }

    public RsaAsymmetricCipher(String base64PrivateKey) {
        this.privateKey = loadPrivateKey(base64PrivateKey);
        this.publicKey = derivePublicKey(this.privateKey);
    }

    @Override
    public String encrypt(String plaintext) {
        return encryptWithPublicKey(publicKey, plaintext);
    }

    @Override
    public String decrypt(String ciphertext) {
        return decryptWithPrivateKey(privateKey, ciphertext);
    }

    /** 静态无状态入口：用指定公钥加密（通用工具 {@link CryptoUtils} 复用）。 */
    static String encryptWithPublicKey(PublicKey publicKey, String plaintext) {
        try {
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, publicKey);
            return Base64.getEncoder().encodeToString(
                    cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("RSA 加密失败", e);
        }
    }

    /** 静态无状态入口：用指定私钥解密（通用工具 {@link CryptoUtils} 复用）。 */
    static String decryptWithPrivateKey(PrivateKey privateKey, String ciphertext) {
        try {
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, privateKey);
            return new String(cipher.doFinal(Base64.getDecoder().decode(ciphertext)),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("RSA 解密失败（私钥不匹配或密文损坏）", e);
        }
    }

    @Override
    public KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(ALGORITHM);
            generator.initialize(KEY_SIZE);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("RSA 密钥对生成失败", e);
        }
    }

    @Override
    public String[] toBase64(KeyPair keyPair) {
        return new String[]{
                Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()),
                Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded())};
    }

    @Override
    public PrivateKey loadPrivateKey(String base64PrivateKey) {
        try {
            byte[] der = Base64.getDecoder().decode(base64PrivateKey);
            return KeyFactory.getInstance(ALGORITHM).generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("RSA 私钥加载失败（需 Base64 PKCS#8）", e);
        }
    }

    @Override
    public PublicKey loadPublicKey(String base64PublicKey) {
        try {
            byte[] der = Base64.getDecoder().decode(base64PublicKey);
            return KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("RSA 公钥加载失败（需 Base64 X.509）", e);
        }
    }

    private static PublicKey derivePublicKey(PrivateKey privateKey) {
        try {
            RSAPrivateCrtKey crt = (RSAPrivateCrtKey) privateKey;
            RSAPublicKeySpec spec = new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent());
            return KeyFactory.getInstance(ALGORITHM).generatePublic(spec);
        } catch (Exception e) {
            throw new IllegalStateException("RSA 公钥反推失败（私钥需为 PKCS#8 CRT 格式）", e);
        }
    }
}
