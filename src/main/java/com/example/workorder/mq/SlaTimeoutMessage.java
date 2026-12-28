package com.example.workorder.mq;

import com.example.workorder.enums.Priority;

/**
 * RabbitMQ SLA 延迟死信消息体：在对应优先级延迟队列到期后进入 DLX，触发超时检查与升级。
 */
public record SlaTimeoutMessage(
        String eventId,
        Long workOrderId,
        Priority priority) {
}
