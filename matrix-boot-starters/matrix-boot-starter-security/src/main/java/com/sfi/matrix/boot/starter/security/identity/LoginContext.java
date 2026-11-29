package com.sfi.matrix.boot.starter.security.identity;

import com.alibaba.ttl.TransmittableThreadLocal;
import com.sfi.matrix.boot.common.datascope.DataScopeDecision;
import com.sfi.matrix.boot.common.datascope.DataScopeHolder;
import com.sfi.matrix.boot.common.datascope.DataScopeKeys;
import com.sfi.matrix.boot.common.exception.BizException;
import com.sfi.matrix.boot.common.exception.GlobalErrorCode;
import com.sfi.matrix.boot.common.util.JsonUtils;
import com.sfi.matrix.boot.starter.data.jpa.audit.ScaffoldAuditorHolder;
import org.springframework.util.ClassUtils;

/**
 * 登录上下文——业务层获取当前身份的唯一入口。
 *
 * <p>底座使用阿里 TransmittableThreadLocal：@Async（TraceTaskDecorator）/ 自建线程池（经 core 的 ScaffoldExecutors 包装）
 * 中照样取得到「提交那一刻」的身份，且不会串号。</p>
 *
 * <p>写入与清理由三条安全链的过滤器负责（finally 强制清理，防线程复用串号）；
 * 业务代码禁止裸取 SecurityContextHolder / request attribute。</p>
 *
 * @author lianghang
 */
public final class LoginContext {

    private static final TransmittableThreadLocal<LoginUser> HOLDER = new TransmittableThreadLocal<>();

    private static final boolean AUDITOR_PRESENT = ClassUtils.isPresent(
            "com.sfi.matrix.boot.starter.data.jpa.audit.ScaffoldAuditorHolder", LoginContext.class.getClassLoader());

    private LoginContext() {
    }

    /** 获取当前登录用户；未登录抛 1001 未认证 */
    public static LoginUser current() {
        LoginUser user = HOLDER.get();
        if (user == null) {
            throw BizException.of(GlobalErrorCode.UNAUTHORIZED);
        }
        return user;
    }

    /** 获取当前登录用户；匿名场景（/online）返回 null */
    public static LoginUser currentOrNull() {
        return HOLDER.get();
    }

    /**
     * 获取当前登录用户账号 ID；未登录抛 1001 未认证
     * @return 账号 ID
     */
    public static Long currentAccountId() {
        LoginUser user = current();
        return user.getAccountId();
    }

    /**
     * 获取当前登录用户账号 ID；匿名场景（/online）返回 null
     * @return 账号 ID
     */
    public static Long currentAccountIdOrNull() {
        LoginUser user = currentOrNull();
        return user == null ? null : user.getAccountId();
    }

    /**
     * 获取当前登录用户租户 ID；未登录抛 1001 未认证
     * @return 租户 ID
     */
    public static String currentTenantId() {
        LoginUser user = current();
        return user.getTenantId();
    }

    /**
     * 获取当前登录用户租户 ID；匿名场景（/online）返回 null
     * @return 租户 ID
     */
    public static String currentTenantIdOrNull() {
        LoginUser user = currentOrNull();
        return user == null ? null : user.getTenantId();
    }

    public static void set(LoginUser user) {
        HOLDER.set(user);
        syncAuditor(user);
        syncDataScope(user);
    }

    public static void clear() {
        HOLDER.remove();
        clearAuditor();
        DataScopeHolder.clear();
    }

    /** 同步审计人（data-jpa 在场时 createBy/updateBy 自动填充）；JPA 缺席时静默跳过 */
    private static void syncAuditor(LoginUser user) {
        if (AUDITOR_PRESENT) {
            ScaffoldAuditorHolder.set(String.valueOf(user.getAccountId()));
        }
    }

    private static void clearAuditor() {
        if (AUDITOR_PRESENT) {
            ScaffoldAuditorHolder.clear();
        }
    }

    /**
     * 同步数据范围决策到 DataScopeHolder：从 attributes 的 JSON 串还原。
     * 未写入该属性（未接入数据权限 / 平台身份）时清空持有器，保证全放行、不串号。
     */
    private static void syncDataScope(LoginUser user) {
        String json = user.getAttributes() == null ? null : user.getAttributes().get(DataScopeKeys.ATTR_DECISION);
        DataScopeDecision decision = (json == null || json.isEmpty())
                ? null : JsonUtils.fromJson(json, DataScopeDecision.class);
        DataScopeHolder.set(decision);
    }
}
