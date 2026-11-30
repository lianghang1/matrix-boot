package com.sfi.matrix.boot.common.apicrypto;

/**
 * 接口传输加密的对称加密扩展点（动态 key）。
 *
 * <p>与存储加密 {@code DataCipher} 的区别：{@code DataCipher} 使用配置里的固定密钥，
 * 本接口由调用方每次传入对称 key——客户端每次请求随机生成，服务端从报文里解出后
 * 传入，实现"一请求一密钥"。</p>
 *
 * <p>密钥格式约定：{@code key} 为 Base64 编码的对称密钥字节串，固定 16 字节
 * （AES-128 与 SM4 同为 16 字节，切算法时客户端无需改密钥长度）。密文格式为
 * {@code Base64(IV || 密文)}，IV 随机生成并拼在密文前，由实现内部处理，调用方零感知。</p>
 *
 * @author lianghang
 */
public interface TransportCipher {

    /** 用本次请求的对称 key 加密明文（返回 Base64 密文，内含 IV）。 */
    String encrypt(String key, String plaintext);

    /** 用本次请求的对称 key 解密密文（入参为 encrypt 的输出）。 */
    String decrypt(String key, String ciphertext);
}
