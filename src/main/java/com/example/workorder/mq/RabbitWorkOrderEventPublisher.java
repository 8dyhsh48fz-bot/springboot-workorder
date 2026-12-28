package com.example.workorder.mq;

import com.example.workorder.config.RabbitMqConfig;
import com.example.workorder.enums.Priority;
import com.example.workorder.event.WorkOrderEvent;
import com.example.workorder.event.WorkOrderEventPublisher;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 事件发布器：异步通知 + 按优先级投递 SLA 延迟队列。
 */
@Component
@ConditionalOnProperty(name = "app.mq.enabled", havingValue = "true")
public class RabbitWorkOrderEventPublisher implements WorkOrderEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    public RabbitWorkOrderEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void publish(WorkOrderEvent event) {
        WorkOrderNotificationMessage notifyMsg = new WorkOrderNotificationMessage(
                event.eventId(),
                event.workOrderId(),
                event.fromStatus(),
                event.toStatus(),
                event.operatorId(),
                event.handlerId(),
                event.priority(),
                event.remark());
        rabbitTemplate.convertAndSend(
                RabbitMqConfig.NOTIFY_EXCHANGE,
                RabbitMqConfig.NOTIFY_ROUTING_KEY,
                notifyMsg,
                msg -> {
                    msg.getMessageProperties().setMessageId(event.eventId());
                    return msg;
                });

        if (event.scheduleSla()) {
            Priority priority = event.priority() == null ? Priority.NORMAL : event.priority();
            SlaTimeoutMessage slaMsg = new SlaTimeoutMessage(
                    event.eventId(), event.workOrderId(), priority);
            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.SLA_DELAY_EXCHANGE,
                    RabbitMqConfig.delayRoutingKey(priority),
                    slaMsg,
                    msg -> {
                        msg.getMessageProperties().setMessageId(event.eventId());
                        return msg;
                    });
        }
    }
}
