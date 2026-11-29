package com.sfi.matrix.boot.starter.data.jpa.datachange;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 留痕测试仓储。
 *
 * @author lianghang
 */
public interface UntrackedRepository extends JpaRepository<UntrackedRecord, Long> {
}
