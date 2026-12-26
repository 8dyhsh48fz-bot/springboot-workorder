package com.example.workorder.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.workorder.common.BusinessException;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 状态机集中在这里：所有改状态的方法都走 changeStatus()，
 * 先校验能不能转，再改状态、记日志。两个写库动作包在一个事务里，
 * 一个失败就一起回滚，不会出现“状态改了、日志没记”的脏数据。
 */
@Service
public class WorkOrderServiceImpl extends ServiceImpl<WorkOrderMapper, WorkOrder>
        implements WorkOrderService {

    private final WorkOrderLogMapper logMapper;

    public WorkOrderServiceImpl(WorkOrderLogMapper logMapper) {
        this.logMapper = logMapper;
    }

    @Override
    @Transactional
    public WorkOrder create(WorkOrder order, Long applicantId) {
        if (order.getTitle() == null || order.getTitle().isBlank()) {
            throw new BusinessException("标题不能为空");
        }
        if (order.getDescription() == null || order.getDescription().isBlank()) {
            throw new BusinessException("问题描述不能为空");
        }
        if (applicantId == null) {
            throw new BusinessException("申请人不能为空");
        }
        order.setApplicantId(applicantId);
        order.setStatus(WorkOrderStatus.SUBMITTED);
        if (order.getPriority() == null) {
            order.setPriority(com.example.workorder.enums.Priority.NORMAL);
        }
        LocalDateTime now = LocalDateTime.now();
        order.setCreateTime(now);
        order.setUpdateTime(now);
        save(order);
        writeLog(order.getId(), applicantId, null, WorkOrderStatus.SUBMITTED, "提交工单");
        return order;
    }

    @Override
    @Transactional
    public WorkOrder approve(Long id, Long operatorId, String remark) {
        return changeStatus(id, operatorId, WorkOrderStatus.APPROVED, remark);
    }

    @Override
    @Transactional
    public WorkOrder reject(Long id, Long operatorId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("驳回必须写理由");
        }
        WorkOrder order = changeStatus(id, operatorId, WorkOrderStatus.REJECTED, reason);
        order.setRejectReason(reason);
        updateById(order);
        return order;
    }

    @Override
    @Transactional
    public WorkOrder assign(Long id, Long handlerId, Long operatorId) {
        if (handlerId == null) {
            throw new BusinessException("指派必须指定处理人");
        }
        // 先按状态机校验，再赋值处理人
        WorkOrder changed = changeStatus(id, operatorId, WorkOrderStatus.ASSIGNED, "指派给处理人 " + handlerId);
        changed.setHandlerId(handlerId);
        updateById(changed);
        return changed;
    }

    @Override
    @Transactional
    public WorkOrder start(Long id, Long operatorId) {
        return changeStatus(id, operatorId, WorkOrderStatus.IN_PROGRESS, "开始处理");
    }

    @Override
    @Transactional
    public WorkOrder finish(Long id, Long operatorId, String remark) {
        WorkOrder order = changeStatus(id, operatorId, WorkOrderStatus.DONE, remark);
        order.setCompleteTime(LocalDateTime.now());
        updateById(order);
        return order;
    }

    @Override
    public Page<WorkOrder> pageList(long page, long size, String keyword, WorkOrderStatus status, Long applicantId) {
        LambdaQueryWrapper<WorkOrder> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(WorkOrder::getTitle, keyword)
                    .or().like(WorkOrder::getDescription, keyword)
                    .or().like(WorkOrder::getLocation, keyword);
        }
        if (status != null) {
            wrapper.eq(WorkOrder::getStatus, status);
        }
        if (applicantId != null) {
            wrapper.eq(WorkOrder::getApplicantId, applicantId);
        }
        wrapper.orderByDesc(WorkOrder::getId);
        return page(new Page<>(page, size), wrapper);
    }

    @Override
    public List<WorkOrderLog> logs(Long workOrderId) {
        LambdaQueryWrapper<WorkOrderLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WorkOrderLog::getWorkOrderId, workOrderId)
                .orderByAsc(WorkOrderLog::getId);
        return logMapper.selectList(wrapper);
    }

    // ---------- 私有方法：状态流转的唯一入口 ----------

    private WorkOrder changeStatus(Long id, Long operatorId, WorkOrderStatus target, String remark) {
        WorkOrder order = getOrThrow(id);
        WorkOrderStatus from = order.getStatus();
        if (!from.canTransitionTo(target)) {
            throw new BusinessException("状态不允许流转：" + from.getDesc() + " -> " + target.getDesc());
        }
        order.setStatus(target);
        order.setUpdateTime(LocalDateTime.now());
        updateById(order);
        writeLog(id, operatorId, from, target, remark);
        return order;
    }

    private WorkOrder getOrThrow(Long id) {
        WorkOrder order = getById(id);
        if (order == null) {
            throw new BusinessException("工单不存在，id=" + id);
        }
        return order;
    }

    private void writeLog(Long workOrderId, Long operatorId, WorkOrderStatus from,
                          WorkOrderStatus to, String remark) {
        WorkOrderLog log = new WorkOrderLog();
        log.setWorkOrderId(workOrderId);
        log.setOperatorId(operatorId);
        log.setFromStatus(from);
        log.setToStatus(to);
        log.setRemark(remark);
        log.setCreateTime(LocalDateTime.now());
        logMapper.insert(log);
    }
}
