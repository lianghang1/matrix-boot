package com.sfi.matrix.boot.data.datascope;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 数据权限测试仓储。
 *
 * @author lianghang
 */
public interface ScopedRepository extends JpaRepository<ScopedRecord, Long> {
}
