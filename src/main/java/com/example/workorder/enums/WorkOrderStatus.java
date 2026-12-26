package com.example.workorder.enums;

import com.baomidou.mybatisplus.annotation.EnumValue;

/**
 * 工单状态，核心就是这个状态机。学枚举 + 状态流转的地方。
 * 正常流转：SUBMITTED 待审核 -> APPROVED 待指派 -> ASSIGNED 已指派
 *          -> IN_PROGRESS 处理中 -> DONE 已完成
 * 驳回：SUBMITTED -> REJECTED 已驳回（终态，不能再流转）
 */
public enum WorkOrderStatus {

    SUBMITTED(10, "待审核"),
    APPROVED(20, "待指派"),
    REJECTED(30, "已驳回"),
    ASSIGNED(40, "已指派"),
    IN_PROGRESS(50, "处理中"),
    DONE(60, "已完成");

    @EnumValue
    private final int code;
    private final String desc;

    WorkOrderStatus(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public int getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    /** 当前状态能不能走到目标状态？Service 每次改状态前都先调它校验。 */
    public boolean canTransitionTo(WorkOrderStatus target) {
        return switch (this) {
            case SUBMITTED -> target == APPROVED || target == REJECTED;
            case APPROVED -> target == ASSIGNED;
            case ASSIGNED -> target == IN_PROGRESS;
            case IN_PROGRESS -> target == DONE;
            // REJECTED、DONE 是终态，哪儿都去不了
            case REJECTED, DONE -> false;
        };
    }

    public static WorkOrderStatus fromCode(int code) {
        for (WorkOrderStatus s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        throw new IllegalArgumentException("未知工单状态码：" + code);
    }
}
