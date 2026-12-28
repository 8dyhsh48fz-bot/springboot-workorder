package com.example.workorder.mq;

import com.example.workorder.config.RabbitMqConfig;
import com.example.workorder.entity.MqConsumedEvent;
import com.example.workorder.mapper.MqConsumedEventMapper;
import com.example.workorder.service.SlaEscalationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * RabbitMQ 消费者：处理异步通知队列与 SLA 死信超时队列。
 */
@Component
@ConditionalOnProperty(name = "app.mq.enabled", havingValue = "true")
public class RabbitWorkOrderListeners {

    private static final Logger log = LoggerFactory.getLogger(RabbitWorkOrderListeners.class);
    private static final String CONSUMER_NOTIFY = "NOTIFY";

    private final SlaEscalationService slaEscalationService;
    private final MqConsumedEventMapper consumedEventMapper;

    public RabbitWorkOrderListeners(SlaEscalationService slaEscalationService,
                                    MqConsumedEventMapper consumedEventMapper) {
        this.slaEscalationService = slaEscalationService;
        this.consumedEventMapper = consumedEventMapper;
    }

    @RabbitListener(queues = RabbitMqConfig.NOTIFY_QUEUE)
    public void onNotification(WorkOrderNotificationMessage msg) {
        String dedupKey = CONSUMER_NOTIFY + ":" + msg.eventId();
        if (consumedEventMapper.selectById(dedupKey) != null) {
            return;
        }
        MqConsumedEvent record = new MqConsumedEvent();
        record.setEventId(dedupKey);
        record.setConsumerName(CONSUMER_NOTIFY);
        record.setWorkOrderId(msg.workOrderId());
        record.setConsumedTime(LocalDateTime.now());
        try {
            consumedEventMapper.insert(record);
        } catch (DuplicateKeyException e) {
            return;
        }
        log.info("[Notify] workOrderId={}, status: {} -> {}, handlerId={}, remark={}",
                msg.workOrderId(), msg.fromStatus(), msg.toStatus(), msg.handlerId(), msg.remark());
    }

    @RabbitListener(queues = RabbitMqConfig.SLA_DLX_QUEUE)
    public void onSlaTimeout(SlaTimeoutMessage msg) {
        slaEscalationService.handleTimeout(msg.eventId(), msg.workOrderId());
    }
}
