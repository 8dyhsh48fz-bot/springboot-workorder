package com.example.workorder.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态机规则本身的测试：每个状态能去哪、不能去哪。
 * 这是纯逻辑，不需要 Mock 任何东西。
 */
@DisplayName("WorkOrderStatus 状态流转规则")
class WorkOrderStatusTest {

    @Test
    @DisplayName("正常链路每一步都允许")
    void normalChainAllowed() {
        assertTrue(WorkOrderStatus.SUBMITTED.canTransitionTo(WorkOrderStatus.APPROVED));
        assertTrue(WorkOrderStatus.SUBMITTED.canTransitionTo(WorkOrderStatus.REJECTED));
        assertTrue(WorkOrderStatus.APPROVED.canTransitionTo(WorkOrderStatus.ASSIGNED));
        assertTrue(WorkOrderStatus.ASSIGNED.canTransitionTo(WorkOrderStatus.IN_PROGRESS));
        assertTrue(WorkOrderStatus.IN_PROGRESS.canTransitionTo(WorkOrderStatus.DONE));
    }

    @Test
    @DisplayName("跳步和回退都不允许")
    void skippingAndGoingBackNotAllowed() {
        assertFalse(WorkOrderStatus.SUBMITTED.canTransitionTo(WorkOrderStatus.ASSIGNED));
        assertFalse(WorkOrderStatus.SUBMITTED.canTransitionTo(WorkOrderStatus.DONE));
        assertFalse(WorkOrderStatus.APPROVED.canTransitionTo(WorkOrderStatus.IN_PROGRESS));
        assertFalse(WorkOrderStatus.IN_PROGRESS.canTransitionTo(WorkOrderStatus.ASSIGNED));
        assertFalse(WorkOrderStatus.ASSIGNED.canTransitionTo(WorkOrderStatus.APPROVED));
    }

    @Test
    @DisplayName("REJECTED 和 DONE 是终态，哪儿都去不了")
    void terminalStates() {
        for (WorkOrderStatus target : WorkOrderStatus.values()) {
            assertFalse(WorkOrderStatus.REJECTED.canTransitionTo(target));
            assertFalse(WorkOrderStatus.DONE.canTransitionTo(target));
        }
    }

    @Test
    @DisplayName("状态码和数据库里存的数字对应")
    void fromCode() {
        assertEquals(WorkOrderStatus.SUBMITTED, WorkOrderStatus.fromCode(10));
        assertEquals(WorkOrderStatus.DONE, WorkOrderStatus.fromCode(60));
        assertThrows(IllegalArgumentException.class, () -> WorkOrderStatus.fromCode(999));
    }
}
