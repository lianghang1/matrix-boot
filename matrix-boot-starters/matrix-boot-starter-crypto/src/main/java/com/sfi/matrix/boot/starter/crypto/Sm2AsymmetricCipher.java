package com.sfi.matrix.boot.starter.crypto;

import com.sfi.matrix.boot.common.apicrypto.AsymmetricCipher;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECParameterSpec;
import org.bouncycastle.jce.spec.ECPublicKeySpec;
import org.bouncycastle.math.ec.ECPoint;

import javax.crypto.Cipher;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * SM2 非对称传输实现（国密/信创）：公钥加密对称 key，私钥解密。
 *
 * <p>曲线 sm2p256v1，密文为 C1C3C2 裸格式（首字节 0x04，非 DER）——BC 的
 * {@code Cipher.getInstance("SM2", "BC")} 默认即此格式，与前端 sm-crypto 对齐时
 * 无需额外转换。服务端只配 Base64 PKCS#8 私钥，公钥由私钥反推得到供自测。</p>
 *
 * <p>BC Provider 在本类加载时注册（幂等），不依赖全局 Security 配置。</p>
 *
 * @author lianghang
 */
public class Sm2AsymmetricCipher implements AsymmetricCipher {

    private static final String ALGORITHM = "EC";
    private static final String CIPHER = "SM2";
    private static final String CURVE = "sm2p256v1";

    static {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    private final PrivateKey privateKey;
    private final PublicKey publicKey;

    /** 无参构造：仅供线下生成密钥对/导出，不加载私钥，不能用于加解密。 */
    public Sm2AsymmetricCipher() {
        this.privateKey = null;
        this.publicKey = null;
    }

    public Sm2AsymmetricCipher(String base64PrivateKey) {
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
            Cipher cipher = Cipher.getInstance(CIPHER, BouncyCastleProvider.PROVIDER_NAME);
            cipher.init(Cipher.ENCRYPT_MODE, publicKey);
            return Base64.getEncoder().encodeToString(
                    cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SM2 加密失败", e);
        }
    }

    /** 静态无状态入口：用指定私钥解密（通用工具 {@link CryptoUtils} 复用）。 */
    static String decryptWithPrivateKey(PrivateKey privateKey, String ciphertext) {
        try {
            Cipher cipher = Cipher.getInstance(CIPHER, BouncyCastleProvider.PROVIDER_NAME);
            cipher.init(Cipher.DECRYPT_MODE, privateKey);
            return new String(cipher.doFinal(Base64.getDecoder().decode(ciphertext)),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("SM2 解密失败（私钥不匹配或密文损坏）", e);
        }
    }

    @Override
    public KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(ALGORITHM,
                    BouncyCastleProvider.PROVIDER_NAME);
            generator.initialize(new ECGenParameterSpec(CURVE));
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("SM2 密钥对生成失败", e);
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
            return KeyFactory.getInstance(ALGORITHM, BouncyCastleProvider.PROVIDER_NAME)
                    .generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("SM2 私钥加载失败（需 Base64 PKCS#8，曲线 sm2p256v1）", e);
        }
    }

    @Override
    public PublicKey loadPublicKey(String base64PublicKey) {
        try {
            byte[] der = Base64.getDecoder().decode(base64PublicKey);
            return KeyFactory.getInstance(ALGORITHM, BouncyCastleProvider.PROVIDER_NAME)
                    .generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("SM2 公钥加载失败（需 Base64 X.509）", e);
        }
    }

    /** 服务端只配私钥，公钥由 d*G 反推，省去下发时两份密钥都要管的负担。 */
    private static PublicKey derivePublicKey(PrivateKey privateKey) {
        try {
            ECPrivateKey bcPrivate = (ECPrivateKey) privateKey;
            ECParameterSpec params = bcPrivate.getParameters();
            ECPoint q = params.getG().multiply(bcPrivate.getD()).normalize();
            ECPublicKeySpec spec = new ECPublicKeySpec(q, params);
            return KeyFactory.getInstance(ALGORITHM, BouncyCastleProvider.PROVIDER_NAME)
                    .generatePublic(spec);
        } catch (Exception e) {
            throw new IllegalStateException("SM2 公钥反推失败", e);
        }
    }
}
