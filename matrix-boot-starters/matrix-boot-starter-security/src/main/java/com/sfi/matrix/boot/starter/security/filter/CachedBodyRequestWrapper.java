package com.sfi.matrix.boot.starter.security.filter;

import javax.servlet.ReadListener;
import javax.servlet.ServletInputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 缓存请求体内容的 HttpServletRequest 包装器。
 *
 * <p>过滤器若需先读 body（如验签、加解密），而流只能消费一次——包装后内容驻留内存，
 * Controller 仍可再次读取，前置处理与业务处理互不干扰。</p>
 *
 * @author lianghang
 */
public class CachedBodyRequestWrapper extends HttpServletRequestWrapper {

    private final byte[] cachedBody;

    public CachedBodyRequestWrapper(HttpServletRequest request) throws IOException {
        this(request, readAll(request.getInputStream()));
    }

    /**
     * 用指定内容构造（接口传输解密后重建明文 body 用）：请求体为解密后的明文字节，
     * 下游 Controller 与访问日志 Filter 均读到明文，而非原始密文信封。
     */
    public CachedBodyRequestWrapper(HttpServletRequest request, byte[] body) {
        super(request);
        this.cachedBody = body == null ? new byte[0] : body;
    }

    private static byte[] readAll(javax.servlet.ServletInputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(1024);
        byte[] buffer = new byte[4096];
        int len;
        while ((len = in.read(buffer)) != -1) {
            bos.write(buffer, 0, len);
        }
        return bos.toByteArray();
    }

    public String getBodyString() {
        return new String(cachedBody, StandardCharsets.UTF_8);
    }

    @Override
    public ServletInputStream getInputStream() {
        final ByteArrayInputStream bais = new ByteArrayInputStream(cachedBody);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return bais.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int read() {
                return bais.read();
            }
        };
    }

    @Override
    public java.io.BufferedReader getReader() {
        return new java.io.BufferedReader(
                new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }
}
