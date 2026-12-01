package com.sfi.matrix.boot.web.response;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.core.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.core.crypto.CryptoUtils;
import com.sfi.matrix.boot.core.exception.BizException;
import com.sfi.matrix.boot.core.exception.GlobalErrorCode;
import com.sfi.matrix.boot.core.result.R;
import com.sfi.matrix.boot.web.apicrypto.ApiCryptoContext;
import com.sfi.matrix.boot.web.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.web.response.annotation.ApiResponseIgnore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import javax.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;

/**
 * 统一响应 Advice：对 Controller 返回值统一包装为 {@link R}，并对需要传输加密的响应加密 data。
 *
 * <p>包装由 {@code matrix-boot.response-wrap.enabled} 控制，默认开启；标 {@link ApiResponseIgnore}
 * 的方法 / 类跳过包装；文件流与流式响应原样放行。已是 {@link R} 的返回值不重复包装。</p>
 *
 * <p>加密使用请求阶段解出的对称 key 加密 data，code / message / traceId 保持明文，
 * 仅对请求侧判定需要加密的请求生效。需要加密但 key 丢失时抛 {@code BizException(CRYPTO_ERROR)}，
 * 由全局异常处理返回无 data 的失败响应，不返回明文。</p>
 *
 * @author lianghang
 */
@ControllerAdvice
public class ApiResponseAdvice implements ResponseBodyAdvice<Object> {

    private static final Logger log = LoggerFactory.getLogger(ApiResponseAdvice.class);

    private final ObjectMapper objectMapper;
    private final ResponseWrapProperties wrapProperties;
    private final ObjectProvider<ApiCryptoProperties> cryptoProperties;

    public ApiResponseAdvice(ObjectMapper objectMapper,
                             ResponseWrapProperties wrapProperties,
                             ObjectProvider<ApiCryptoProperties> cryptoProperties) {
        this.objectMapper = objectMapper;
        this.wrapProperties = wrapProperties;
        this.cryptoProperties = cryptoProperties;
    }

    @Override
    public boolean supports(MethodParameter returnType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return wrapProperties.isEnabled() || ApiCryptoContext.isActive();
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public Object beforeBodyWrite(Object body, MethodParameter returnType,
                                  MediaType selectedContentType,
                                  Class<? extends HttpMessageConverter<?>> selectedConverterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        // 文件流 / 流式响应原样放行
        if (isRawType(returnType, selectedConverterType)) {
            return body;
        }

        boolean encrypt = ApiCryptoContext.isActive();
        boolean wrap = wrapProperties.isEnabled() && !isResponseIgnore(returnType);
        if (!wrap && !encrypt) {
            return body;
        }

        // 已是 R 不重复包装；关包装但需加密时仍包 R 承载密文
        R r = (body instanceof R) ? (R) body : R.ok(body);

        if (encrypt && r.getData() != null) {
            String key = ApiCryptoContext.getSymmetricKey();
            if (key == null) {
                throw new BizException(GlobalErrorCode.CRYPTO_ERROR);
            }
            ApiCryptoProperties properties = cryptoProperties.getIfAvailable();
            if (properties == null) {
                throw new BizException(GlobalErrorCode.CRYPTO_ERROR);
            }
            try {
                // 加密前写明文响应快照，供访问日志采集
                writePlainResponseSnapshot(objectMapper.writeValueAsString(r));
                String dataJson = objectMapper.writeValueAsString(r.getData());
                String cipher = CryptoUtils.encrypt(properties.getSymmetric(), key, dataJson);
                r.setData(cipher);
            } catch (BizException e) {
                throw e;
            } catch (Exception e) {
                log.error("[api-response] 响应加密失败: {}", e.getMessage(), e);
                throw new BizException(GlobalErrorCode.CRYPTO_ERROR);
            }
        }

        // String 转换器：序列化整个 R 并显式带 UTF-8，避免中文乱码
        if (isStringConverter(selectedConverterType)) {
            response.getHeaders().setContentType(
                    new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8));
            try {
                return objectMapper.writeValueAsString(r);
            } catch (Exception e) {
                log.error("[api-response] 响应序列化失败: {}", e.getMessage(), e);
                throw new IllegalStateException("响应序列化失败", e);
            }
        }

        return r;
    }

    /** 注解只跳过包装，是否加密由请求侧标记决定；方法级优先于类级。 */
    private boolean isResponseIgnore(MethodParameter returnType) {
        return AnnotatedElementUtils.hasAnnotation(returnType.getMethod(), ApiResponseIgnore.class)
                || AnnotatedElementUtils.hasAnnotation(returnType.getContainingClass(), ApiResponseIgnore.class);
    }

    /** 文件流 / 流式响应：返回类型或转换器任一命中即跳过。 */
    private boolean isRawType(MethodParameter returnType,
                              Class<? extends HttpMessageConverter<?>> converterType) {
        Class<?> type = returnType.getParameterType();
        if (type != null && (byte[].class.isAssignableFrom(type)
                || Resource.class.isAssignableFrom(type)
                || StreamingResponseBody.class.isAssignableFrom(type)
                || ResponseBodyEmitter.class.isAssignableFrom(type))) {
            return true;
        }
        if (converterType == null) {
            return false;
        }
        String name = converterType.getName();
        return name.contains("ByteArrayHttpMessageConverter")
                || name.contains("ResourceHttpMessageConverter");
    }

    private boolean isStringConverter(Class<? extends HttpMessageConverter<?>> converterType) {
        return converterType != null && converterType.getName().contains("StringHttpMessageConverter");
    }

    /** 明文响应快照：AccessLogFilter 在 finally 从 request attribute 读取。 */
    private void writePlainResponseSnapshot(String plainJson) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes) {
            HttpServletRequest request = ((ServletRequestAttributes) attrs).getRequest();
            request.setAttribute(AccessLogAttributes.PLAIN_RESPONSE_BODY, plainJson);
        }
    }
}
