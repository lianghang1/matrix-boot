package com.sfi.matrix.boot.starter.crypto;

import com.sfi.matrix.boot.common.apicrypto.TransportCipher;
import org.bouncycastle.crypto.engines.SM4Engine;
import org.bouncycastle.crypto.modes.CBCBlockCipher;
import org.bouncycastle.crypto.paddings.PKCS7Padding;
import org.bouncycastle.crypto.paddings.PaddedBufferedBlockCipher;
import org.bouncycastle.crypto.params.KeyParameter;
import org.bouncycastle.crypto.params.ParametersWithIV;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * SM4-CBC 传输加密实现（国密/信创，一请求一密钥）。
 *
 * <p>与存储加密 {@link Sm4DataCipher} 的区别同 AES：本实现 key 由调用方每次传入，
 * 16 字节，与 AES-CBC 一致。密文格式 {@code Base64(16 字节随机 IV || SM4 密文)}，
 * IV 内部生成并拼接，调用方零感知。</p>
 *
 * @author lianghang
 */
public class Sm4CbcTransportCipher implements TransportCipher {

    private static final int KEY_LENGTH = 16;
    private static final int IV_LENGTH = 16;

    private final SecureRandom random = new SecureRandom();

    @Override
    public String encrypt(String key, String plaintext) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            byte[] encrypted = sm4(true, keyBytes(key), iv, plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("SM4-CBC 传输加密失败", e);
        }
    }

    @Override
    public String decrypt(String key, String ciphertext) {
        try {
            byte[] all = Base64.getDecoder().decode(ciphertext);
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(all, 0, iv, 0, IV_LENGTH);
            byte[] plain = sm4(false, keyBytes(key), iv,
                    java.util.Arrays.copyOfRange(all, IV_LENGTH, all.length));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("SM4-CBC 传输解密失败（密钥不一致或密文损坏）", e);
        }
    }

    private static byte[] keyBytes(String key) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(key);
        } catch (Exception e) {
            throw new IllegalStateException("传输对称 key 不是合法 Base64", e);
        }
        if (bytes.length != KEY_LENGTH) {
            throw new IllegalStateException("传输对称 key 解码后必须是 16 字节（实际 " + bytes.length + "）");
        }
        return bytes;
    }

    private byte[] sm4(boolean forEncrypt, byte[] key, byte[] iv, byte[] input) throws Exception {
        PaddedBufferedBlockCipher cipher = new PaddedBufferedBlockCipher(
                new CBCBlockCipher(new SM4Engine()), new PKCS7Padding());
        cipher.init(forEncrypt, new ParametersWithIV(new KeyParameter(key), iv));
        byte[] buffer = new byte[cipher.getOutputSize(input.length)];
        int len = cipher.processBytes(input, 0, input.length, buffer, 0);
        len += cipher.doFinal(buffer, len);
        byte[] result = new byte[len];
        System.arraycopy(buffer, 0, result, 0, len);
        return result;
    }
}
