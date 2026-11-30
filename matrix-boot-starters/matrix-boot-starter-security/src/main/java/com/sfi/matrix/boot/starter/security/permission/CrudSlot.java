package com.sfi.matrix.boot.starter.security.permission;

/**
 * CRUD 端点槽位：把 {@code BaseCrudController} 的固定端点与 {@link CrudPerm} 的属性一一绑定。
 *
 * <p>拦截器读端点方法上的 {@link CrudPermSlot} 确定槽位，再从 controller 类的 {@link CrudPerm}
 * 取该槽位权限码——<b>显式映射，不靠方法名猜测</b>。基类新增端点时新增一个枚举值、
 * 在端点方法上标 {@code @CrudPermSlot}，子类在 {@code @CrudPerm} 补一个属性即可。</p>
 *
 * @author lianghang
 */
public enum CrudSlot {
    /** 对应 list / listByPlan 端点 */
    LIST,
    /** 对应 get 端点 */
    GET,
    /** 对应 save 端点 */
    SAVE,
    /** 对应 delete 端点 */
    DELETE
}
