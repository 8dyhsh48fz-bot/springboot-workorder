package com.example.workorder.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 本地无 RabbitMQ 时的默认发布器：仅记录结构化事件日志。
 */
@Component
@ConditionalOnProperty(name = "app.mq.enabled", havingValue = "false", matchIfMissing = true)
public class LoggingWorkOrderEventPublisher implements WorkOrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LoggingWorkOrderEventPublisher.class);

    @Override
    public void publish(WorkOrderEvent event) {
        log.info("[LocalEvent] eventId={}, orderId={}, {} -> {}, scheduleSla={}",
                event.eventId(), event.workOrderId(), event.fromStatus(),
                event.toStatus(), event.scheduleSla());
    }
}
