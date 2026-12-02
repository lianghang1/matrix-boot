package com.sfi.matrix.boot.web.xss;

import com.sfi.matrix.boot.core.util.CollUtils;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * XSS 过滤器，对所有请求的参数与 body 做尖括号转义。
 *
 * <p>以请求包装器方式实现，默认全站生效（multipart 二进制上传除外，见
 * {@link #shouldNotFilter(HttpServletRequest)}）；{@code matrix-boot.web.xss.exclude-urls}
 * 支持按 Ant 风格排除（如富文本编辑接口）——排除名单走 {@code shouldNotFilter}，
 * 命中即放行原始请求。</p>
 *
 * @author lianghang
 */
public class XssFilter extends OncePerRequestFilter {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private final List<String> excludeUrls;

    public XssFilter(List<String> excludeUrls) {
        this.excludeUrls = excludeUrls;
    }

    /**
     * multipart 请求必须放行，不能交给 XssRequestWrapper。
     *
     * <p>包装器构造时会先调用 {@code super.getParameterMap()} 触发容器解析 form，
     * 这一步会消费/关闭 multipart 的原始输入流；随后 {@code readAndEscape()} 再读流即抛
     * {@code IOException: Stream closed}，请求在过滤器链阶段就失败（前端只看到“系统繁忙”）。
     * 即便不抛错，把二进制文件按 UTF-8 读成字符串再转义也会破坏文件内容。
     * 文件上传内容不适合、也不需要尖括号转义，与 AccessLogFilter 跳过 multipart 的口径一致。</p>
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String contentType = request.getContentType();
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
            return true;
        }
        if (CollUtils.isEmpty(excludeUrls)) {
            return false;
        }
        String uri = request.getRequestURI();
        for (String pattern : excludeUrls) {
            if (MATCHER.match(pattern, uri)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        filterChain.doFilter(new XssRequestWrapper(request), response);
    }
}
