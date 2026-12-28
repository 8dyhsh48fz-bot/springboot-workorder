package com.example.workorder.event;

/**
 * 工单领域事件发布抽象：默认日志兜底，启用 app.mq.enabled=true 时切到 RabbitMQ。
 */
public interface WorkOrderEventPublisher {

    void publish(WorkOrderEvent event);
}
