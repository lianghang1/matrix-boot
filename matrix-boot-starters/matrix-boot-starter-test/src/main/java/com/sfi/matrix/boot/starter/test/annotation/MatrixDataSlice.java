package com.sfi.matrix.boot.starter.test.annotation;

import com.sfi.matrix.boot.data.jpa.config.DataJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 数据层测试切片：只装配 JPA 相关自动配置 + matrix-data-jpa 基础设施。
 *
 * <p>在 {@link DataJpaTest} 之上补齐框架侧数据层约定：雪花 ID 主键生成、
 * JPA Auditing（审计人由 core 身份上下文（{@link com.sfi.matrix.boot.core.identity.LoginContext}）提供，配合
 * {@code @WithAuditor} 直接断言 createBy/updateBy）。实体与 Repository 由
 * 测试类所在的宿主启动类默认包扫描纳入——扫描注解统一收敛到测试侧，
 * 框架与业务 AutoConfiguration 不再声明扫描。测试类路径放 H2 即内存库运行，
 * 无需外部数据库。</p>
 *
 * <p>用法：{@code @MatrixDataSlice} 标注测试类，注入 Repository 直接测；
 * 默认每个测试方法事务回滚，不留脏数据。</p>
 *
 * @author lianghang
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@DataJpaTest
@ImportAutoConfiguration(DataJpaAutoConfiguration.class)
public @interface MatrixDataSlice {
}
