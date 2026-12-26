package com.example.workorder.enums;

import com.baomidou.mybatisplus.annotation.EnumValue;

/**
 * 角色与权限（Service 层统一校验，见 WorkOrderServiceImpl.requireRole）：
 * APPLICANT 申请人：提交工单、删除自己待审核/已驳回的工单
 * APPROVER  审核员：审核通过、驳回、指派处理人、删除待审核/已驳回的工单
 * HANDLER   处理员：开始处理、完成指派给自己的工单
 */
public enum Role {
    APPLICANT("APPLICANT", "申请人"),
    APPROVER("APPROVER", "审核员"),
    HANDLER("HANDLER", "处理员");

    @EnumValue
    private final String code;
    private final String desc;

    Role(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public String getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }
}
