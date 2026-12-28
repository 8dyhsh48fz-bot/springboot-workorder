package com.example.workorder.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.entity.MqConsumedEvent;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.MqConsumedEventMapper;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * SLA 超时自动升级服务：
 * <ol>
 *   <li>通过 {@code mq_consumed_event} 主键唯一约束实现消息级幂等去重；</li>
 *   <li>通过带状态范围 + {@code sla_escalated = false} 的 CAS 更新实现业务级幂等，
 *       仅对仍处于待审核/待指派/已指派且未升级过的工单触发升级，已开始处理或已完结工单直接跳过；</li>
 *   <li>升级与审计日志同一事务落库，并在提交后失效详情与列表缓存。</li>
 * </ol>
 */
@Service
public class SlaEscalationService {

    private static final Logger log = LoggerFactory.getLogger(SlaEscalationService.class);
    private static final String CONSUMER_SLA = "SLA_TIMEOUT";
    private static final List<WorkOrderStatus> ESCALATABLE_STATUSES = List.of(
            WorkOrderStatus.SUBMITTED,
            WorkOrderStatus.APPROVED,
            WorkOrderStatus.ASSIGNED);

    private final WorkOrderMapper workOrderMapper;
    private final WorkOrderLogMapper logMapper;
    private final MqConsumedEventMapper consumedEventMapper;

    public SlaEscalationService(WorkOrderMapper workOrderMapper,
                                WorkOrderLogMapper logMapper,
                                MqConsumedEventMapper consumedEventMapper) {
        this.workOrderMapper = workOrderMapper;
        this.logMapper = logMapper;
        this.consumedEventMapper = consumedEventMapper;
    }

    /**
     * 处理 SLA 超时事件。
     *
     * @return {@code true} 表示实际触发了工单升级，{@code false} 表示重复投递或工单无需升级（幂等跳过）
     */
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#workOrderId"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public boolean handleTimeout(String eventId, Long workOrderId) {
        if (eventId == null || eventId.isBlank() || workOrderId == null) {
            return false;
        }
        String dedupKey = CONSUMER_SLA + ":" + eventId;
        if (consumedEventMapper.selectById(dedupKey) != null) {
            log.info("[SLA] duplicate event skipped: eventId={}, workOrderId={}", eventId, workOrderId);
            return false;
        }

        WorkOrder order = workOrderMapper.selectById(workOrderId);
        LocalDateTime now = LocalDateTime.now();
        MqConsumedEvent record = new MqConsumedEvent();
        record.setEventId(dedupKey);
        record.setConsumerName(CONSUMER_SLA);
        record.setWorkOrderId(workOrderId);
        record.setConsumedTime(now);
        try {
            consumedEventMapper.insert(record);
        } catch (DuplicateKeyException e) {
            log.info("[SLA] concurrent duplicate event skipped: eventId={}", eventId);
            return false;
        }

        if (order == null || Boolean.TRUE.equals(order.getSlaEscalated())
                || !ESCALATABLE_STATUSES.contains(order.getStatus())) {
            log.info("[SLA] order no longer escalatable: workOrderId={}, status={}",
                    workOrderId, order == null ? "NOT_FOUND" : order.getStatus());
            return false;
        }

        Integer currentVersion = order.getVersion() == null ? 0 : order.getVersion();
        LambdaUpdateWrapper<WorkOrder> uw = new LambdaUpdateWrapper<WorkOrder>()
                .eq(WorkOrder::getId, workOrderId)
                .in(WorkOrder::getStatus, ESCALATABLE_STATUSES)
                .eq(WorkOrder::getSlaEscalated, false)
                .eq(WorkOrder::getVersion, currentVersion)
                .set(WorkOrder::getSlaEscalated, true)
                .set(WorkOrder::getEscalatedAt, now)
                .set(WorkOrder::getPriority, Priority.URGENT)
                .set(WorkOrder::getUpdateTime, now)
                .set(WorkOrder::getVersion, currentVersion + 1);

        if (workOrderMapper.update(null, uw) == 0) {
            log.info("[SLA] order changed concurrently before escalation: workOrderId={}", workOrderId);
            return false;
        }

        WorkOrderLog audit = new WorkOrderLog();
        audit.setWorkOrderId(workOrderId);
        audit.setOperatorId(null);
        audit.setFromStatus(order.getStatus());
        audit.setToStatus(order.getStatus());
        audit.setRemark("SLA超时自动升级为紧急工单");
        audit.setCreateTime(now);
        logMapper.insert(audit);
        log.warn("[SLA] escalated workOrderId={} from priority={} to URGENT",
                workOrderId, order.getPriority());
        return true;
    }
}
