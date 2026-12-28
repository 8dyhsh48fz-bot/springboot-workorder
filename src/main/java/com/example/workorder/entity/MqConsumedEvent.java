package com.example.workorder.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * MQ 消费幂等去重记录：通过主键唯一约束保证同一 eventId 不会被重复消费。
 */
@TableName("mq_consumed_event")
public class MqConsumedEvent {

    @TableId(type = IdType.INPUT)
    private String eventId;
    private String consumerName;
    private Long workOrderId;
    private LocalDateTime consumedTime;

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    public String getConsumerName() { return consumerName; }
    public void setConsumerName(String consumerName) { this.consumerName = consumerName; }

    public Long getWorkOrderId() { return workOrderId; }
    public void setWorkOrderId(Long workOrderId) { this.workOrderId = workOrderId; }

    public LocalDateTime getConsumedTime() { return consumedTime; }
    public void setConsumedTime(LocalDateTime consumedTime) { this.consumedTime = consumedTime; }
}
