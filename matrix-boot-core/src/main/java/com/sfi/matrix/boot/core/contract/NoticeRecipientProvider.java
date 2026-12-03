package com.sfi.matrix.boot.core.contract;

import java.util.Collections;
import java.util.List;

/**
 * 通知公告接收人解析 SPI：给不依赖身份模块的通用模块一个"按范围查 accountId"的契约。
 *
 * <p>典型场景：消息中心（support）发布公告时，需把 ALL/ROLE/DEPT 范围展开成接收人
 * accountId 列表，但 support 不能反向依赖 iam。通用模块只依赖本接口，iam 实现并注册为 Bean。</p>
 *
 * <p>accountId 口径与审计人一致：{@code LoginUser.accountId} 的字符串形式
 * （即 sys_user.id）。SPECIFIED 范围调用方可直接透传，无需走本接口。</p>
 *
 * @author lianghang
 */
public interface NoticeRecipientProvider {

    /**
     * 按范围解析接收人 accountId 列表。
     *
     * @param scopeType  范围类型：ALL / ROLE / DEPT
     * @param scopeValue 范围值：ROLE 为角色ID列表，DEPT 为部门ID列表，ALL 忽略
     * @param tenantId   租户ID（全员/角色/部门均限定在当前租户内）
     * @return 接收人 accountId 字符串列表（去重、仅启用用户）
     */
    List<String> resolveRecipients(String scopeType, List<String> scopeValue, String tenantId);

    /** 缺省实现：不做展开（业务未实现 SPI 时返回空列表，调用方需提示）。 */
    static NoticeRecipientProvider noop() {
        return (scopeType, scopeValue, tenantId) -> Collections.emptyList();
    }
}
