package com.sfi.matrix.boot.starter.web;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.common.desensitize.annotation.BankCardDesensitize;
import com.sfi.matrix.boot.common.desensitize.annotation.ChineseNameDesensitize;
import com.sfi.matrix.boot.common.desensitize.annotation.EmailDesensitize;
import com.sfi.matrix.boot.common.desensitize.annotation.IdCardDesensitize;
import com.sfi.matrix.boot.common.desensitize.annotation.MobileDesensitize;
import com.sfi.matrix.boot.common.desensitize.annotation.SliderDesensitize;
import com.sfi.matrix.boot.common.desensitize.annotation.DesensitizeBy;
import com.sfi.matrix.boot.common.desensitize.handler.DesensitizationHandler;
import com.sfi.matrix.boot.common.desensitize.handler.MobileDesensitizeHandler;
import com.sfi.matrix.boot.starter.web.xss.XssRequestWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脱敏注解与 XSS 转义的单元测试。
 *
 * <p>逐类型断言脱敏输出格式（含 CUSTOM 前后缀保留），并验证 XSS 转义只处理
 * 尖括号、JSON body 转义后结构仍可被 Jackson 正常解析。</p>
 *
 * @author lianghang
 */
class DesensitizeAndXssTest {

    private final ObjectMapper mapper = new ObjectMapper();

    static class UserDto {
        @MobileDesensitize
        public String phone = "13800001234";

        @EmailDesensitize
        public String email = "zhangsan@example.com";

        @IdCardDesensitize
        public String idCard = "110101199001011234";

        @BankCardDesensitize
        public String bankCard = "6222021234567890567";

        @ChineseNameDesensitize
        public String name = "张三丰";

        @SliderDesensitize(prefixKeep = 2, suffixKeep = 2)
        public String custom = "ABCD1234EFGH";

        /** 未标注字段：验证零侵入，脱敏器不应改动它 */
        public String plain = "no-mask-field";
    }

    @Test
    void desensitizeAllTypes() throws Exception {
        String json = mapper.writeValueAsString(new UserDto());
        assertTrue(json.contains("138****1234"), json);
        assertTrue(json.contains("z****@example.com"), json);
        assertTrue(json.contains("110101****1234"), json);
        assertTrue(json.contains("6222****0567"), json);
        assertTrue(json.contains("张****"), json);
        assertTrue(json.contains("AB****GH"), json);
        assertFalse(json.contains("13800001234"));
        // 未标注字段保持明文
        assertTrue(json.contains("no-mask-field"), json);
    }

    /** 自定义注解通过 @DesensitizeBy 注册 handler，验证可扩展能力 */
    @Documented
    @Target(ElementType.FIELD)
    @Retention(RetentionPolicy.RUNTIME)
    @JacksonAnnotationsInside
    @DesensitizeBy(handler = UpperCaseHandler.class)
    @interface UpperCase {
    }

    static class UpperCaseHandler implements DesensitizationHandler<UpperCase> {
        @Override
        public String desensitize(String origin, UpperCase annotation) {
            return origin.toUpperCase();
        }
    }

    static class CustomDto {
        @UpperCase
        public String code = "abcd1234";
    }

    @Test
    void customAnnotationWithHandler() throws Exception {
        String json = mapper.writeValueAsString(new CustomDto());
        assertTrue(json.contains("ABCD1234"), json);
    }

    /** 带 disable 属性的注解，验证阶段 3 权限豁免 */
    @Documented
    @Target(ElementType.FIELD)
    @Retention(RetentionPolicy.RUNTIME)
    @JacksonAnnotationsInside
    @DesensitizeBy(handler = MaskCodeHandler.class)
    @interface MaskCode {
        String disable() default "";
    }

    static class MaskCodeHandler implements DesensitizationHandler<MaskCode> {
        @Override
        public String desensitize(String origin, MaskCode annotation) {
            return origin.substring(0, 2) + "****";
        }
    }

    static class DisableDto {
        @MaskCode(disable = "true")
        public String noMask = "AB123456";

        @MaskCode(disable = "false")
        public String masked = "CD123456";

        @MaskCode
        public String defaultMasked = "EF123456";

        /** 引用不存在的 Bean：求值失败必须保守脱敏，不泄露明文 */
        @MaskCode(disable = "@notExistBean.has('x')")
        public String failSafe = "GH123456";
    }

    @Test
    void disableExpression() throws Exception {
        String json = mapper.writeValueAsString(new DisableDto());
        assertTrue(json.contains("AB123456"), json);   // disable=true 出明文
        assertTrue(json.contains("CD****"), json);      // disable=false 脱敏
        assertTrue(json.contains("EF****"), json);      // 默认脱敏
        assertTrue(json.contains("GH****"), json);      // 求值异常兜底脱敏
        assertFalse(json.contains("CD123456"), json);
        assertFalse(json.contains("GH123456"), json);
    }

    @Test
    void xssEscapeParams() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter("name", "<script>alert(1)</script>");
        request.addParameter("normal", "abc");
        XssRequestWrapper wrapper = new XssRequestWrapper(request);
        assertEquals("&lt;script&gt;alert(1)&lt;/script&gt;", wrapper.getParameter("name"));
        assertEquals("abc", wrapper.getParameter("normal"));
    }

    @Test
    void xssEscapeJsonBodyKeepsStructure() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        String body = "{\"title\":\"<img src=x onerror=alert(1)>\",\"amount\":12.5}";
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        request.setContentType("application/json");
        String escaped;
        try {
            XssRequestWrapper wrapper = new XssRequestWrapper(request);
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            java.io.InputStream in = wrapper.getInputStream();
            byte[] chunk = new byte[4096];
            int len;
            while ((len = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, len);
            }
            escaped = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        // 结构仍可被 Jackson 解析，值内标签已被转义
        Map<String, Object> parsed = new ObjectMapper().readValue(escaped, Map.class);
        assertEquals("<img src=x onerror=alert(1)>".replace("<", "&lt;").replace(">", "&gt;"),
                parsed.get("title"));
        assertEquals(12.5, parsed.get("amount"));
    }
}
