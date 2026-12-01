package com.sfi.matrix.boot.core.crypto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 传输加解密算法测试：覆盖 SM3 标准测试向量。
 *
 * @author lianghang
 */
class CryptoStarterTest {

    @Test
    void sm3StandardVector() {
        // GB/T 32905-2016 标准测试向量：SM3("abc")
        assertEquals("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
                Sm3DigestUtils.digestHex("abc"));
    }
}
