package com.sfi.matrix.boot.common.apicrypto;

import java.security.KeyPair;

/**
 * 接口传输加密的非对称加密扩展点。
 *
 * <p>用途：服务端持私钥，客户端持线下分发的公钥。客户端随机生成对称 key 后用
 * 公钥加密放进请求，服务端用私钥解出对称 key。公钥公开不会泄露——没有私钥解不开。</p>
 *
 * <p>算法可切换：RSA 与 SM2（国密/信创），由 starter-crypto 按配置装配。密钥对生成
 * 供线下分发使用（工具/命令行），运行时服务端只加载私钥。</p>
 *
 * @author lianghang
 */
public interface AsymmetricCipher {

    /** 用公钥加密（客户端侧语义，服务端工具也可用于自测）。 */
    String encrypt(String plaintext);

    /** 用私钥解密（服务端核心能力）。 */
    String decrypt(String ciphertext);

    /** 生成密钥对（线下分发用，不参与运行时请求）。 */
    KeyPair generateKeyPair();

    /** 密钥对转 Base64 文本（PEM 去头尾），供配置/分发；返回 [私钥, 公钥]。 */
    String[] toBase64(KeyPair keyPair);

    /** 从 Base64 文本加载私钥（服务端启动时用）。 */
    java.security.PrivateKey loadPrivateKey(String base64PrivateKey);

    /** 从 Base64 文本加载公钥（自测/工具类用）。 */
    java.security.PublicKey loadPublicKey(String base64PublicKey);
}
