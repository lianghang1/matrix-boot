package com.sfi.matrix.boot.starter.test;

import com.sfi.matrix.boot.starter.data.jpa.entity.BaseEntity;

import javax.persistence.Entity;
import javax.persistence.Table;

/**
 * 数据切片自证测试的演示实体（顶层类，模拟业务方真实形态）。
 *
 * @author lianghang
 */
@Entity
@Table(name = "t_demo_task")
public class DemoTask extends BaseEntity {

    private String title;

    private Boolean deleted = Boolean.FALSE;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
