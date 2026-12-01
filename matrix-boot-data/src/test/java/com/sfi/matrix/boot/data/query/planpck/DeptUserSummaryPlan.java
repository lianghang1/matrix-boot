package com.sfi.matrix.boot.data.query.planpck;

import com.sfi.matrix.boot.data.query.plan.annotation.ColumnX;
import com.sfi.matrix.boot.data.query.plan.annotation.JoinColumnX;
import com.sfi.matrix.boot.data.query.plan.annotation.JoinTableX;

import com.sfi.matrix.boot.data.query.plan.annotation.TableX;

/**
 * 计划二：用户联表计划（用户 → 部门）。
 */
@TableX(name = "t_user", alias = "u")
@JoinTableX(name = "t_dept", alias = "d",
        columns = @JoinColumnX(name = "id", referencedColumnName = "dept_id"))
public class DeptUserSummaryPlan {

    @ColumnX("u.name")
    private String userName;

    @ColumnX("d.dept_name")
    private String deptName;

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getDeptName() {
        return deptName;
    }

    public void setDeptName(String deptName) {
        this.deptName = deptName;
    }
}
