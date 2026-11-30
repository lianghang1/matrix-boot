package com.sfi.matrix.boot.starter.security.apicrypto.advice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.common.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.common.result.R;
import com.sfi.matrix.boot.starter.crypto.CryptoUtils;
import com.sfi.matrix.boot.starter.security.apicrypto.support.ApiCryptoModeResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * 响应体加密 Advice：需要加密的接口，把统一响应体 {@code R.data} 换成密文字符串。
 *
 * <p>只处理 {@link R} 类型且 {@code data != null} 的成功/失败响应——非 R 返回值
 * （文件流、String 等）原样放行。加密用请求阶段存入上下文的同一把对称 key，
 * 客户端用自己生成时的 key 即可解密，无需服务端再传密钥。</p>
 *
 * <p>结构不变：{@code {code, message, data: <密文>, traceId}}——code/message/traceId
 * 保持明文，客户端先读 code 判成败，成功再用 key 解 data。</p>
 *
 * @author lianghang
 */
@ControllerAdvice
public class ApiCryptoResponseBodyAdvice implements ResponseBodyAdvice<Object> {

    private static final Logger log = LoggerFactory.getLogger(ApiCryptoResponseBodyAdvice.class);

    private final ApiCryptoModeResolver resolver;
    private final ObjectMapper objectMapper;
    private final ApiCryptoProperties properties;

    public ApiCryptoResponseBodyAdvice(ApiCryptoModeResolver resolver, ObjectMapper objectMapper,
                                       ApiCryptoProperties properties) {
        this.resolver = resolver;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return resolver.shouldEncrypt(returnType);
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        // 非 R 或 data 为空：原样返回，不加密
        if (!(body instanceof R)) {
            return body;
        }
        R r = (R) body;
        if (r.getData() == null) {
            return body;
        }
        String key = ApiCryptoContext.getSymmetricKey();
        if (key == null) {
            // 请求阶段没走到解密（如 global 模式下的 GET 无 body），没有可用的 key，响应不加密
            return body;
        }
        try {
            String dataJson = objectMapper.writeValueAsString(r.getData());
            String cipher = CryptoUtils.encrypt(properties.getSymmetric(), key, dataJson);
            r.setData(cipher);
            return r;
        } catch (Exception e) {
            log.error("[api-crypto] 响应加密失败: {}", e.getMessage(), e);
            throw new IllegalStateException("响应数据加密失败", e);
        }
    }
}
