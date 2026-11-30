package com.sfi.matrix.boot.starter.crypto;

import com.sfi.matrix.boot.common.apicrypto.TransportCipher;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-CBC 传输加密实现（一请求一密钥）。
 *
 * <p>与存储加密 {@link AesDataCipher}（AES-GCM + 固定口令派生 key）刻意分开：
 * 本实现每次由调用方传入对称 key——客户端随机生成 16 字节、Base64 后经非对称加密
 * 放进报文，服务端解出后传入。算法固定 AES-128-CBC，与 SM4-CBC 同为 16 字节 key，
 * 切换算法时客户端无需改密钥长度。</p>
 *
 * <p>密文格式 {@code Base64(16 字节随机 IV || CBC 密文)}，IV 内部生成并拼接，
 * 调用方零感知。CBC 只保证机密性，完整性由非对称信封的不可伪造性间接保证
 * （攻击者无私钥拿不到对称 key，无法构造合法密文）。</p>
 *
 * @author lianghang
 */
public class AesCbcTransportCipher implements TransportCipher {

    private static final int KEY_LENGTH = 16;
    private static final int IV_LENGTH = 16;

    private final SecureRandom random = new SecureRandom();

    @Override
    public String encrypt(String key, String plaintext) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec(key), new IvParameterSpec(iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("AES-CBC 传输加密失败", e);
        }
    }

    @Override
    public String decrypt(String key, String ciphertext) {
        try {
            byte[] all = Base64.getDecoder().decode(ciphertext);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec(key), new IvParameterSpec(all, 0, IV_LENGTH));
            byte[] plain = cipher.doFinal(all, IV_LENGTH, all.length - IV_LENGTH);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("AES-CBC 传输解密失败（密钥不一致或密文损坏）", e);
        }
    }

    private static SecretKeySpec keySpec(String key) {
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(key);
        } catch (Exception e) {
            throw new IllegalStateException("传输对称 key 不是合法 Base64", e);
        }
        if (keyBytes.length != KEY_LENGTH) {
            throw new IllegalStateException("传输对称 key 解码后必须是 16 字节（实际 " + keyBytes.length + "）");
        }
        return new SecretKeySpec(keyBytes, "AES");
    }
}
