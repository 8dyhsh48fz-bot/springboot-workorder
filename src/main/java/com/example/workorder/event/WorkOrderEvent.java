package com.example.workorder.event;

import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;

/**
 * 工单领域事件：在事务内发布，通过 @TransactionalEventListener(AFTER_COMMIT)
 * 保证只有数据库提交成功后才投递 RabbitMQ。
 */
public record WorkOrderEvent(
        String eventId,
        Long workOrderId,
        WorkOrderStatus fromStatus,
        WorkOrderStatus toStatus,
        Long operatorId,
        Long handlerId,
        Priority priority,
        long slaDelayMillis,
        String remark,
        boolean scheduleSla) {
}
