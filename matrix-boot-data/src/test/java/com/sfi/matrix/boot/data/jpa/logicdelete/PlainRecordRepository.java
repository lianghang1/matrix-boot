package com.sfi.matrix.boot.data.jpa.logicdelete;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * @author lianghang
 */
public interface PlainRecordRepository extends JpaRepository<PlainRecord, Long> {
}
