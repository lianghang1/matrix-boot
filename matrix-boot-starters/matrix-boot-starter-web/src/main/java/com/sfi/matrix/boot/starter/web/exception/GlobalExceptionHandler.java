package com.sfi.matrix.boot.starter.web.exception;

import com.sfi.matrix.boot.common.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.common.util.StringUtils;
import com.sfi.matrix.boot.common.exception.BizException;
import com.sfi.matrix.boot.common.exception.ErrorCode;
import com.sfi.matrix.boot.common.exception.GlobalErrorCode;
import com.sfi.matrix.boot.common.result.R;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import javax.servlet.http.HttpServletRequest;
import javax.validation.ConstraintViolationException;

/**
 * 全局异常处理器。
 *
 * <p>规约：
 * <ul>
 *   <li>业务异常（BizException）只打 warn——它是可预期的业务失败，打 error 会淹没告警；</li>
 *   <li>未知异常打 error（自动带 MDC traceId）并向外隐藏堆栈细节；</li>
 *   <li>HTTP 状态码恒为 200：错误语义由响应体 {@code R.code} 表达（ErrorCode.getCode()），
 *       ErrorCode 携带的 httpStatus 仅作业务侧参考，不写入 HTTP 响应状态。</li>
 * </ul>
 *
 * @author lianghang
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<R<Void>> handleBiz(BizException e) {
        ErrorCode ec = e.getErrorCode();
        log.warn("[biz] code={} message={}", ec.getCode(), e.getMessage());
        return build(ec, e.getMessage(), e);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<R<Void>> handleValidation(BindException e) {
        FieldError fe = e.getBindingResult().getFieldError();
        String message = fe == null ? GlobalErrorCode.BAD_REQUEST.getMessage()
                : fe.getField() + " " + fe.getDefaultMessage();
        return build(GlobalErrorCode.BAD_REQUEST, message, e);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<R<Void>> handleConstraint(ConstraintViolationException e) {
        String message = e.getConstraintViolations().isEmpty()
                ? GlobalErrorCode.BAD_REQUEST.getMessage()
                : e.getConstraintViolations().iterator().next().getMessage();
        return build(GlobalErrorCode.BAD_REQUEST, message, e);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<R<Void>> handleUnreadable(HttpMessageNotReadableException e) {
        log.warn("[request] 请求体不可读: {}", e.getMessage());
        return build(GlobalErrorCode.BAD_REQUEST, "请求体格式错误", e);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<R<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        log.warn("[request] 缺失请求参数: {}", e.getParameterName());
        return build(GlobalErrorCode.BAD_REQUEST, "缺失请求参数: " + e.getParameterName(), e);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<R<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("[request] 参数类型错误: {}={}", e.getName(), e.getValue());
        return build(GlobalErrorCode.BAD_REQUEST, "参数类型错误: " + e.getName(), e);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<R<Void>> handleMethod(HttpRequestMethodNotSupportedException e) {
        return build(GlobalErrorCode.METHOD_NOT_ALLOWED, null, e);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<R<Void>> handleUnknown(Exception e) {
        log.error("[system] 未捕获异常", e);
        // 对外隐藏内部细节，避免泄漏堆栈/SQL 等信息
        return build(GlobalErrorCode.SYSTEM_ERROR, null, e);
    }

    private ResponseEntity<R<Void>> build(ErrorCode ec, String customMessage, Throwable error) {
        // 桥接给访问日志 Filter：异常已被本处理器转成 R.fail，不会再抛到 Filter，
        // 通过 request attribute 传递异常详情供其记录 success 判定与堆栈。
        markException(error);
        String message = StringUtils.defaultIfEmpty(customMessage, ec.getMessage());
        // HTTP 恒 200，错误语义只在响应体 R.code 表达；不用 ec.getHttpStatus()
        return ResponseEntity.ok(R.fail(ec, message));
    }

    /** 把异常写入 request attribute；无请求上下文（如异步兜底）时静默跳过。 */
    private void markException(Throwable error) {
        if (error == null) {
            return;
        }
        try {
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            if (attrs instanceof ServletRequestAttributes) {
                HttpServletRequest request = ((ServletRequestAttributes) attrs).getRequest();
                request.setAttribute(AccessLogAttributes.SYSTEM_EXCEPTION, error);
            }
        } catch (Exception ignored) {
            // 访问日志增强不能反噬异常处理
        }
    }
}
