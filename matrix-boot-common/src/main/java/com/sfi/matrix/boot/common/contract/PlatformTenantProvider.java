package com.sfi.matrix.boot.common.contract;

/**
 * 平台租户 ID 提供者：给需要「平台级兜底租户」的通用模块一个无业务依赖的契约。
 *
 * <p>典型场景：字典/参数等平台基础数据归属于平台租户，写入时需拿到该租户 ID。
 * 通用模块只依赖本接口，不反向依赖身份权限模块的具体 Service。</p>
 *
 * <p>实现由业务侧（iam）提供并注册为 Bean；未实现时调用方需自行兜底。</p>
 *
 * @author lianghang
 */
public interface PlatformTenantProvider {

    /**
     * 返回平台租户 ID。
     *
     * @return 平台租户 ID；平台域未初始化时抛业务异常
     */
    String getPlatformTenantId();
}
