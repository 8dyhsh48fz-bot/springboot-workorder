package com.example.workorder.mq;

import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;

/**
 * RabbitMQ 异步通知消息体（JSON 传输）。
 */
public record WorkOrderNotificationMessage(
        String eventId,
        Long workOrderId,
        WorkOrderStatus fromStatus,
        WorkOrderStatus toStatus,
        Long operatorId,
        Long handlerId,
        Priority priority,
        String remark) {
}
