package com.example.workorder.enums;

import com.baomidou.mybatisplus.annotation.EnumValue;

/**
 * 角色：先做最简单的三角色，权限校验在 Service 里用 if 判断。
 * APPLICANT 申请人：只能提交、看自己的工单
 * APPROVER  审核员：能审核、指派
 * HANDLER   处理员：能开始处理、完成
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
