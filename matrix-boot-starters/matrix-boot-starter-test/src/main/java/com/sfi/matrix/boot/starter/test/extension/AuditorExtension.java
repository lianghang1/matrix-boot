package com.sfi.matrix.boot.starter.test.extension;

import com.sfi.matrix.boot.core.identity.LoginContext;
import com.sfi.matrix.boot.core.identity.LoginUser;
import com.sfi.matrix.boot.starter.test.annotation.WithAuditor;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.reflect.Method;

/**
 * {@link WithAuditor} 的 JUnit 扩展：测试方法前装一个合成登录身份、方法后清理。
 *
 * <p>审计人现在来自 core 的 {@link LoginContext} 当前身份 accountId，
 * 本扩展据此合成 LoginUser，保证 JPA Auditing 与数据权限切面取到一致的身份。</p>
 *
 * @author lianghang
 */
public class AuditorExtension implements BeforeEachCallback, AfterEachCallback {

    @Override
    public void beforeEach(ExtensionContext context) {
        WithAuditor annotation = resolve(context);
        long accountId = annotation == null ? 1L : annotation.value();
        LoginUser user = new LoginUser();
        user.setAccountId(accountId);
        LoginContext.set(user);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        LoginContext.clear();
    }

    private WithAuditor resolve(ExtensionContext context) {
        Method method = context.getRequiredTestMethod();
        WithAuditor annotation = AnnotatedElementUtils.findMergedAnnotation(method, WithAuditor.class);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(context.getRequiredTestClass(), WithAuditor.class);
        }
        return annotation;
    }
}
