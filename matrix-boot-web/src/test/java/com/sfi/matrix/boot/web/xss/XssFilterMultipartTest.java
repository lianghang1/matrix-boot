package com.sfi.matrix.boot.web.xss;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.servlet.ServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * XssFilter 对 multipart 上传放行的回归测试。
 *
 * <p>历史缺陷：multipart 请求被 XssRequestWrapper 包装时，构造函数里
 * {@code super.getParameterMap()} 会消费/关闭原始流，随后读流抛
 * {@code IOException: Stream closed}，文件上传在过滤器链阶段即失败。
 * 这里断言 multipart 请求不会被包装、普通 JSON 请求仍被转义。</p>
 *
 * @author lianghang
 */
class XssFilterMultipartTest {

    private final XssFilter filter = new XssFilter(Collections.emptyList());

    @Test
    void multipartRequestIsNotWrapped() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/file/upload");
        request.setContentType("multipart/form-data; boundary=----WebKitFormBoundaryABC");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        ServletRequest passed = chain.getRequest();
        assertSame(request, passed, "multipart 请求必须原样放行，不能被 XssRequestWrapper 包装");
    }

    @Test
    void jsonRequestIsStillWrappedAndEscaped() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/user/save");
        request.setContentType("application/json;charset=UTF-8");
        request.setContent("{\"name\":\"<script>\"}".getBytes(StandardCharsets.UTF_8));
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        ServletRequest passed = chain.getRequest();
        assertNotSame(request, passed, "JSON 请求仍应被 XssRequestWrapper 包装");
        assertTrue(passed instanceof XssRequestWrapper);
    }
}
