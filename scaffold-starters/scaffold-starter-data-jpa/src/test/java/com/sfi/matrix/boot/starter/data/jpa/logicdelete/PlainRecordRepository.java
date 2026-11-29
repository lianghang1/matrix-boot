package com.sfi.matrix.boot.starter.data.jpa.logicdelete;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * @author lianghang
 */
public interface PlainRecordRepository extends JpaRepository<PlainRecord, Long> {
}
