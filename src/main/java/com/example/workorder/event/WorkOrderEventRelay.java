package com.example.workorder.event;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 事务提交后中继器：保证工单状态和审计日志落库成功后再发送 MQ 消息，
 * 避免事务回滚或未提交时下游消费到脏状态。
 */
@Component
public class WorkOrderEventRelay {

    private final WorkOrderEventPublisher publisher;

    public WorkOrderEventRelay(WorkOrderEventPublisher publisher) {
        this.publisher = publisher;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onWorkOrderEvent(WorkOrderEvent event) {
        publisher.publish(event);
    }
}
