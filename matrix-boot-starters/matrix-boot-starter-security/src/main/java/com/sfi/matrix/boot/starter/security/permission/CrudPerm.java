package com.sfi.matrix.boot.starter.security.permission;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * CRUD 权限声明：标在继承 {@code BaseCrudController} 的子类 controller 类上，
 * 按 {@link CrudSlot} 四个槽位分别声明权限码，实现列表 / 详情 / 新增 / 删除读写分离。
 *
 * <p>基类端点方法标 {@link CrudPermSlot} 声明自己属于哪个槽位，拦截器读端点槽位后
 * 从本注解取对应码——<b>显式映射，不靠方法名猜测</b>。读写同权的资源四个属性填同一个码；
 * 要分离就填不同码。子类自定义的额外端点不在此列，用方法级 {@link RequirePerm} 单独标。</p>
 *
 * @author lianghang
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface CrudPerm {

    /** 列表端点（list / listByPlan）权限码 */
    String list();

    /** 详情端点（get）权限码 */
    String get();

    /** 新增/修改端点（save）权限码 */
    String save();

    /** 删除端点（delete）权限码 */
    String delete();
}
