package com.sfi.matrix.boot.web.apicrypto.filter;

import com.sfi.matrix.boot.web.apicrypto.ApiCryptoContext;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 请求结束时清理传输加密上下文（对称 key 与加密判定标记）。
 *
 * <p>只做 finally 清理，不参与解密与判定——它们在 RequestBodyAdvice（能拿到方法注解、
 * 做模式判定并打标）。Filter 阶段拿不到 handler 注解，强行在这里判定会绕过请求侧逻辑。</p>
 *
 * <p>线程池复用线程时若不清理，上一请求的 key 与标记会残留给下一请求——下一请求若没带
 * 合法信封、却继承了上一请求的标记，响应侧会用旧 key 加密，造成数据串味。finally 清理是必须的。</p>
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
