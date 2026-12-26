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
 * 状态机规则本身的测试：6 个状态两两组合共 36 对，逐对断言允许/不允许，
 * 不留“没测到的组合”。纯逻辑，不需要 Mock。
 */
@DisplayName("WorkOrderStatus 状态流转规则")
class WorkOrderStatusTest {

    /** 合法转移表：每个状态允许去的目标集合，其余全部非法。 */
    private static final Map<WorkOrderStatus, Set<WorkOrderStatus>> ALLOWED =
            new EnumMap<>(WorkOrderStatus.class);

    static {
        ALLOWED.put(WorkOrderStatus.SUBMITTED,
                EnumSet.of(WorkOrderStatus.APPROVED, WorkOrderStatus.REJECTED));
        ALLOWED.put(WorkOrderStatus.APPROVED, EnumSet.of(WorkOrderStatus.ASSIGNED));
        ALLOWED.put(WorkOrderStatus.ASSIGNED, EnumSet.of(WorkOrderStatus.IN_PROGRESS));
        ALLOWED.put(WorkOrderStatus.IN_PROGRESS, EnumSet.of(WorkOrderStatus.DONE));
        ALLOWED.put(WorkOrderStatus.REJECTED, EnumSet.noneOf(WorkOrderStatus.class));
        ALLOWED.put(WorkOrderStatus.DONE, EnumSet.noneOf(WorkOrderStatus.class));
    }

    @Test
    @DisplayName("6×6=36 对状态转移矩阵穷举：合法链路允许，跳步/回退/自环/终态全部不允许")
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
        assertEquals(36, checked);
    }

    @Test
    @DisplayName("所有状态 canTransitionTo(null) 均为 false")
    void nullTargetNeverAllowed() {
        for (WorkOrderStatus from : WorkOrderStatus.values()) {
            assertFalse(from.canTransitionTo(null), () -> from + " -> null 不应允许");
        }
    }

    @Test
    @DisplayName("fromCode 覆盖全部枚举值，状态码与数据库存储一致")
    void fromCodeAllValues() {
        assertEquals(WorkOrderStatus.SUBMITTED, WorkOrderStatus.fromCode(10));
        assertEquals(WorkOrderStatus.APPROVED, WorkOrderStatus.fromCode(20));
        assertEquals(WorkOrderStatus.REJECTED, WorkOrderStatus.fromCode(30));
        assertEquals(WorkOrderStatus.ASSIGNED, WorkOrderStatus.fromCode(40));
        assertEquals(WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.fromCode(50));
        assertEquals(WorkOrderStatus.DONE, WorkOrderStatus.fromCode(60));
        for (WorkOrderStatus status : WorkOrderStatus.values()) {
            assertEquals(status, WorkOrderStatus.fromCode(status.getCode()));
        }
    }

    @Test
    @DisplayName("fromCode 非法码抛 IllegalArgumentException 并给出中文提示")
    void fromCodeIllegal() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> WorkOrderStatus.fromCode(999));
        assertTrue(e.getMessage().contains("未知工单状态码"));
        assertThrows(IllegalArgumentException.class, () -> WorkOrderStatus.fromCode(0));
        assertThrows(IllegalArgumentException.class, () -> WorkOrderStatus.fromCode(-10));
    }
}
