package com.example.workorder.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态机规则全矩阵测试：7 个状态两两组合共 49 对。
 */
@DisplayName("WorkOrderStatus 状态流转规则")
class WorkOrderStatusTest {

    private static final Map<WorkOrderStatus, Set<WorkOrderStatus>> ALLOWED =
            new EnumMap<>(WorkOrderStatus.class);

    static {
        ALLOWED.put(WorkOrderStatus.SUBMITTED,
                EnumSet.of(WorkOrderStatus.APPROVED, WorkOrderStatus.REJECTED, WorkOrderStatus.CANCELLED));
        ALLOWED.put(WorkOrderStatus.APPROVED,
                EnumSet.of(WorkOrderStatus.ASSIGNED, WorkOrderStatus.CANCELLED));
        ALLOWED.put(WorkOrderStatus.ASSIGNED,
                EnumSet.of(WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.CANCELLED));
        ALLOWED.put(WorkOrderStatus.IN_PROGRESS, EnumSet.of(WorkOrderStatus.DONE));
        ALLOWED.put(WorkOrderStatus.REJECTED, EnumSet.noneOf(WorkOrderStatus.class));
        ALLOWED.put(WorkOrderStatus.DONE, EnumSet.noneOf(WorkOrderStatus.class));
        ALLOWED.put(WorkOrderStatus.CANCELLED, EnumSet.noneOf(WorkOrderStatus.class));
    }

    @Test
    @DisplayName("7×7=49 对状态转移矩阵穷举")
    void fullTransitionMatrix() {
        int checked = 0;
        for (WorkOrderStatus from : WorkOrderStatus.values()) {
            for (WorkOrderStatus to : WorkOrderStatus.values()) {
                boolean expected = ALLOWED.get(from).contains(to);
                assertEquals(expected, from.canTransitionTo(to),
                        () -> from + " -> " + to + " 期望 " + (expected ? "允许" : "不允许"));
                checked++;
            }
        }
        assertEquals(49, checked);
    }

    @Test
    @DisplayName("所有状态 canTransitionTo(null) 均为 false")
    void nullTargetNeverAllowed() {
        for (WorkOrderStatus from : WorkOrderStatus.values()) {
            assertFalse(from.canTransitionTo(null));
        }
    }

    @Test
    @DisplayName("fromCode 覆盖全部枚举值及非法码异常")
    void fromCodeAllAndIllegal() {
        for (WorkOrderStatus status : WorkOrderStatus.values()) {
            assertEquals(status, WorkOrderStatus.fromCode(status.getCode()));
        }
        assertEquals(WorkOrderStatus.CANCELLED, WorkOrderStatus.fromCode(70));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> WorkOrderStatus.fromCode(999));
        assertTrue(e.getMessage().contains("未知工单状态码"));
    }
}
