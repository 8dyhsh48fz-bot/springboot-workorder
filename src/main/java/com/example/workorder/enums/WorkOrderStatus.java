package com.example.workorder.enums;

import com.baomidou.mybatisplus.annotation.EnumValue;

/**
 * 工单状态机。
 * <pre>
 * SUBMITTED (待审核) -> APPROVED (待指派) -> ASSIGNED (已指派) -> IN_PROGRESS (处理中) -> DONE (已完成)
 * SUBMITTED -> REJECTED (已驳回，终态)
 * SUBMITTED / APPROVED / ASSIGNED -> CANCELLED (已取消，终态)
 * </pre>
 */
public enum WorkOrderStatus {

    SUBMITTED(10, "待审核"),
    APPROVED(20, "待指派"),
    REJECTED(30, "已驳回"),
    ASSIGNED(40, "已指派"),
    IN_PROGRESS(50, "处理中"),
    DONE(60, "已完成"),
    CANCELLED(70, "已取消");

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

    /** 当前状态能不能走到目标状态。target 为 null 时一律不允许。 */
    public boolean canTransitionTo(WorkOrderStatus target) {
        if (target == null) {
            return false;
        }
        return switch (this) {
            case SUBMITTED -> target == APPROVED || target == REJECTED || target == CANCELLED;
            case APPROVED -> target == ASSIGNED || target == CANCELLED;
            case ASSIGNED -> target == IN_PROGRESS || target == CANCELLED;
            case IN_PROGRESS -> target == DONE;
            case REJECTED, DONE, CANCELLED -> false;
        };
    }

    public static WorkOrderStatus fromCode(int code) {
        for (WorkOrderStatus s : values()) {
            if (s.code == code) {
                return s;
            }
        }
        throw new IllegalArgumentException("未知工单状态码：" + code
                + "（合法值：10 待审核 / 20 待指派 / 30 已驳回 / 40 已指派 / 50 处理中 / 60 已完成 / 70 已取消）");
    }
}
