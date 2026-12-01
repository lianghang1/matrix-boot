package com.sfi.matrix.boot.web.apicrypto.filter;

import com.sfi.matrix.boot.web.apicrypto.ApiCryptoContext;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 请求结束时清理传输加密上下文（对称 key）。
 *
 * <p>只做 finally 清理，不参与解密——解密在 RequestBodyAdvice（能拿到方法注解、
 * 做模式判定）。Filter 阶段拿不到 handler 注解，强行在这里解密会绕过判定。</p>
 *
 * <p>线程池复用线程时若不清理，上一请求的 key 会残留给下一请求——下一请求若没带
 * 合法信封、但响应侧误判为加密，会用旧 key 加密，造成数据串味。finally 清理是必须的。</p>
 *
 * @author lianghang
 */
public class ApiCryptoCleanupFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            filterChain.doFilter(request, response);
        } finally {
            ApiCryptoContext.clear();
        }
    }
}
