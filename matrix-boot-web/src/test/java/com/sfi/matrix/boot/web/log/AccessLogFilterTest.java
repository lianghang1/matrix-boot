package com.sfi.matrix.boot.web.log;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.core.accesslog.AccessIdentity;
import com.sfi.matrix.boot.core.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.core.accesslog.AccessLogRecord;
import com.sfi.matrix.boot.core.accesslog.AccessLogRecorder;
import com.sfi.matrix.boot.core.constant.TraceConstants;
import com.sfi.matrix.boot.core.result.R;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.servlet.FilterChain;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 统一访问日志 Filter 单测：正常/失败请求均落库、入参响应脱敏截断、身份桥接、文件下载排除。
 *
 * @author lianghang
 */
class AccessLogFilterTest {

    private CapturingRecorder recorder;
    private ObjectProvider<AccessLogRecorder> recorderProvider;
    private AccessLogFilter filter;

    static class CapturingRecorder implements AccessLogRecorder {
        final List<AccessLogRecord> records = new ArrayList<>();

        @Override
        public void record(AccessLogRecord record) {
            records.add(record);
        }
    }

    @BeforeEach
    void setUp() {
        recorder = new CapturingRecorder();
        recorderProvider = new ObjectProvider<AccessLogRecorder>() {
            public AccessLogRecorder getObject(Object... args) { return recorder; }
            public AccessLogRecorder getIfAvailable() { return recorder; }
            public AccessLogRecorder getIfUnique() { return recorder; }
            public AccessLogRecorder getObject() { return recorder; }
        };
        filter = new AccessLogFilter(new ObjectMapper(), recorderProvider,
                true, Collections.emptyList());
        MDC.put(TraceConstants.TRACE_ID_KEY, "test-trace-001");
    }

    @AfterEach
    void tearDown() {
        MDC.remove(TraceConstants.TRACE_ID_KEY);
    }

    /** 执行 Filter，chain 内写入明文 R 响应与身份快照。 */
    private MockHttpServletResponse run(String method, String uri, String body, String contentType,
                                        AccessIdentity identity, int resultCode, String responseJson) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        if (body != null) {
            request.setContent(body.getBytes(StandardCharsets.UTF_8));
        }
        if (contentType != null) {
            request.setContentType(contentType);
        }
        if (identity != null) {
            request.setAttribute(AccessLogAttributes.IDENTITY, identity);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = new FilterChain() {
            public void doFilter(ServletRequest req, ServletResponse resp) {
                try {
                    // 模拟 @RequestBody：Controller 读取 body，ContentCachingRequestWrapper 才会缓存
                    java.io.InputStream in = req.getInputStream();
                    byte[] buf = new byte[4096];
                    while (in.read(buf) != -1) {
                        // drain
                    }
                    resp.setContentType("application/json");
                    resp.setCharacterEncoding("UTF-8");
                    resp.getWriter().write(responseJson);
                    resp.getWriter().flush();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void successRequestRecordsIdentityBodyAndResult() throws Exception {
        String body = "{\"username\":\"张三\",\"password\":\"secret123\"}";
        AccessIdentity identity = new AccessIdentity(1001L, "zhangsan", "OPERATOR", "T001", "dev-001");

        run("POST", "/api/user/save", body, "application/json", identity,
                0, "{\"code\":0,\"message\":\"成功\",\"data\":{\"id\":9}}");

        assertEquals(1, recorder.records.size());
        AccessLogRecord record = recorder.records.get(0);
        assertEquals("test-trace-001", record.getTraceId());
        assertEquals("POST", record.getRequestMethod());
        assertEquals("/api/user/save", record.getRequestUri());
        assertEquals(1001L, record.getUserId());
        assertEquals("zhangsan", record.getUsername());
        assertEquals("OPERATOR", record.getUserType());
        assertEquals("T001", record.getTenantId());
        assertEquals("dev-001", record.getDeviceId());
        assertEquals(0, record.getResultCode());
        assertEquals(Boolean.TRUE, record.getSuccess());
        assertNotNull(record.getDurationMs());
        // 入参脱敏：password 值被替换
        assertTrue(record.getRequestBody().contains("张三"));
        assertFalse(record.getRequestBody().contains("secret123"), "密码必须脱敏");
        assertTrue(record.getRequestBody().contains("***"), "密码应替换为 ***");
        assertNotNull(record.getResponseBody());
    }

    @Test
    void failedRequestIsRecorded() throws Exception {
        // 模拟异常：写 R.fail，同时标记 SYSTEM_EXCEPTION attribute
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/user/save");
        request.setContentType("application/json");
        request.setContent("{}".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        RuntimeException boom = new RuntimeException("boom");
        request.setAttribute(AccessLogAttributes.SYSTEM_EXCEPTION, boom);
        FilterChain chain = new FilterChain() {
            public void doFilter(ServletRequest req, ServletResponse resp) {
                try {
                    resp.setContentType("application/json");
                    resp.getWriter().write("{\"code\":500,\"message\":\"系统错误\",\"data\":null}");
                    resp.getWriter().flush();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };
        filter.doFilter(request, response, chain);

        assertEquals(1, recorder.records.size());
        AccessLogRecord record = recorder.records.get(0);
        assertEquals(Integer.valueOf(500), record.getResultCode());
        assertEquals(Boolean.FALSE, record.getSuccess());
        assertNotNull(record.getErrorMsg());
        assertTrue(record.getErrorMsg().contains("boom"));
    }

    @Test
    void errorStackIsSanitized() throws Exception {
        // 异常堆栈里带 Bearer token，必须脱敏后才落库（与 errorMsg 一致）
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/user/save");
        request.setContentType("application/json");
        request.setContent("{}".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        RuntimeException boom = new RuntimeException("auth failed, Bearer abc123xyz");
        request.setAttribute(AccessLogAttributes.SYSTEM_EXCEPTION, boom);
        FilterChain chain = new FilterChain() {
            public void doFilter(ServletRequest req, ServletResponse resp) {
                try {
                    resp.setContentType("application/json");
                    resp.getWriter().write("{\"code\":500,\"message\":\"系统错误\",\"data\":null}");
                    resp.getWriter().flush();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };
        filter.doFilter(request, response, chain);

        AccessLogRecord record = recorder.records.get(0);
        assertNotNull(record.getErrorStack());
        assertFalse(record.getErrorStack().contains("abc123xyz"), "堆栈中的 Bearer token 必须脱敏");
        assertTrue(record.getErrorStack().contains("Bearer ***"), "堆栈中的敏感串应替换为 ***");
    }

    @Test
    void longBodyIsTruncated() throws Exception {
        StringBuilder sb = new StringBuilder("{\"data\":\"");
        for (int i = 0; i < 100000; i++) {
            sb.append('x');
        }
        sb.append("\"}");
        run("POST", "/api/big", sb.toString(), "application/json", null,
                0, "{\"code\":0,\"message\":\"成功\",\"data\":null}");

        AccessLogRecord record = recorder.records.get(0);
        assertNotNull(record.getRequestBody());
        assertTrue(record.getRequestBody().length() < 100000, "超长 body 应截断");
        assertEquals(Boolean.TRUE, record.getRequestBodyTruncated());
    }

    @Test
    void downloadRequestSkipsBodyCapture() throws Exception {
        run("GET", "/api/export/excel", null, null, null,
                0, "file-bytes");

        assertEquals(1, recorder.records.size());
        AccessLogRecord record = recorder.records.get(0);
        assertEquals("/api/export/excel", record.getRequestUri());
        // 流式/下载排除：不记 body 快照
        assertEquals(null, record.getRequestBody());
        assertEquals(null, record.getResponseBody());
    }
}
