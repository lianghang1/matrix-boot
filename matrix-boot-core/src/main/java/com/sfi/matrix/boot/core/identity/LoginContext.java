package com.sfi.matrix.boot.core.identity;

import com.alibaba.ttl.TransmittableThreadLocal;
import com.sfi.matrix.boot.core.exception.BizException;
import com.sfi.matrix.boot.core.exception.GlobalErrorCode;

/**
 * 当前登录身份容器——业务层获取身份的唯一入口。
 *
 * <p>纯 TTL 容器：只负责存取与清理，不含任何同步钩子。底座使用阿里
 * TransmittableThreadLocal，{@code @Async}（TraceTaskDecorator）/ 自建线程池
 * （经 core 的 MatrixExecutors 包装）中照样取得到「提交那一刻」的身份，且不会串号。</p>
 *
 * <p>写入与清理由 web 层的安全链过滤器负责（finally 强制清理，防线程复用串号）；
 * 审计人、数据范围决策等派生信息由各消费方直接读本容器，不再经中间持有器转发。</p>
 *
 * @author lianghang
 */
public final class LoginContext {

    private static final TransmittableThreadLocal<LoginUser> HOLDER = new TransmittableThreadLocal<>();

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

    /** 获取当前登录用户；匿名场景返回 null */
    public static LoginUser currentOrNull() {
        return HOLDER.get();
    }

    /** 当前账号 ID；未登录抛 1001 */
    public static Long currentAccountId() {
        return current().getAccountId();
    }

    /** 当前账号 ID；匿名返回 null */
    public static Long currentAccountIdOrNull() {
        LoginUser user = currentOrNull();
        return user == null ? null : user.getAccountId();
    }

    /** 当前租户 ID；未登录抛 1001 */
    public static String currentTenantId() {
        return current().getTenantId();
    }

    /** 当前租户 ID；匿名返回 null */
    public static String currentTenantIdOrNull() {
        LoginUser user = currentOrNull();
        return user == null ? null : user.getTenantId();
    }

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    public static void clear() {
        HOLDER.remove();
    }
}
