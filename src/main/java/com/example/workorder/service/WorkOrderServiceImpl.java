package com.example.workorder.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.workorder.common.BusinessException;
import com.example.workorder.config.AppProperties;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.dto.CreateWorkOrderRequest;
import com.example.workorder.dto.PageResult;
import com.example.workorder.dto.WorkOrderSummaryVO;
import com.example.workorder.entity.User;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.Role;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.event.WorkOrderEvent;
import com.example.workorder.mapper.UserMapper;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import com.example.workorder.security.AuthUser;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 工单核心服务：
 * <ul>
 *   <li>状态机 + 原子 CAS + 乐观锁版本号（{@code WHERE id=? AND status=? AND version=?}）防并发覆盖；</li>
 *   <li>同事务写 {@code work_order_log} 审计记录，事务提交后触发 MQ 异步通知与 SLA 延迟队列；</li>
 *   <li>配合 {@code @EnableCaching(order = Ordered.HIGHEST_PRECEDENCE)}，写操作提交后再失效缓存。</li>
 * </ul>
 */
@Service
public class WorkOrderServiceImpl implements WorkOrderService {

    private final WorkOrderMapper workOrderMapper;
    private final WorkOrderLogMapper logMapper;
    private final UserMapper userMapper;
    private final WorkOrderCacheService cacheService;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    public WorkOrderServiceImpl(WorkOrderMapper workOrderMapper,
                                WorkOrderLogMapper logMapper,
                                UserMapper userMapper,
                                WorkOrderCacheService cacheService,
                                ApplicationEventPublisher eventPublisher,
                                AppProperties appProperties) {
        this.workOrderMapper = workOrderMapper;
        this.logMapper = logMapper;
        this.userMapper = userMapper;
        this.cacheService = cacheService;
        this.eventPublisher = eventPublisher;
        this.appProperties = appProperties;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    public WorkOrder create(CreateWorkOrderRequest request, AuthUser operator) {
        requireRole(operator, Role.APPLICANT);
        if (request == null || request.title() == null || request.title().isBlank()) {
            throw new BusinessException("标题不能为空");
        }
        if (request.description() == null || request.description().isBlank()) {
            throw new BusinessException("问题描述不能为空");
        }

        Priority priority = request.priority() == null ? Priority.NORMAL : request.priority();
        long slaSeconds = resolveSlaSeconds(priority);
        LocalDateTime now = LocalDateTime.now();

        WorkOrder toSave = new WorkOrder();
        toSave.setTitle(request.title().trim());
        toSave.setDescription(request.description().trim());
        toSave.setCategory(request.category());
        toSave.setLocation(request.location());
        toSave.setPriority(priority);
        toSave.setStatus(WorkOrderStatus.SUBMITTED);
        toSave.setApplicantId(operator.id());
        toSave.setSlaDeadline(now.plusSeconds(slaSeconds));
        toSave.setSlaEscalated(false);
        toSave.setVersion(0);
        toSave.setCreateTime(now);
        toSave.setUpdateTime(now);
        workOrderMapper.insert(toSave);

        writeLog(toSave.getId(), operator.id(), null, WorkOrderStatus.SUBMITTED, "提交工单");
        publishEvent(toSave.getId(), null, WorkOrderStatus.SUBMITTED, operator.id(),
                null, priority, slaSeconds * 1000L, "提交工单", true);
        return toSave;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder approve(Long id, AuthUser operator, String remark) {
        requireRole(operator, Role.APPROVER);
        String effectiveRemark = (remark == null || remark.isBlank()) ? "审核通过" : remark.trim();
        return changeStatus(id, operator.id(), WorkOrderStatus.APPROVED, effectiveRemark, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder reject(Long id, AuthUser operator, String reason) {
        requireRole(operator, Role.APPROVER);
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("驳回必须写理由");
        }
        String trimmed = reason.trim();
        return changeStatus(id, operator.id(), WorkOrderStatus.REJECTED, trimmed,
                uw -> uw.set(WorkOrder::getRejectReason, trimmed),
                order -> order.setRejectReason(trimmed));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder assign(Long id, Long handlerId, AuthUser operator) {
        requireRole(operator, Role.APPROVER);
        if (handlerId == null) {
            throw new BusinessException("指派必须指定处理人");
        }
        User handler = userMapper.selectById(handlerId);
        if (handler == null) {
            throw new BusinessException(404, "指定的处理人不存在");
        }
        if (handler.getRole() != Role.HANDLER) {
            throw new BusinessException(400, "只能指派给处理员（HANDLER）角色");
        }
        return changeStatus(id, operator.id(), WorkOrderStatus.ASSIGNED,
                "指派给处理人 " + handlerId,
                uw -> uw.set(WorkOrder::getHandlerId, handlerId),
                order -> order.setHandlerId(handlerId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder start(Long id, AuthUser operator) {
        requireRole(operator, Role.HANDLER);
        return changeStatus(id, operator.id(), WorkOrderStatus.IN_PROGRESS, "开始处理", null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder finish(Long id, AuthUser operator, String remark) {
        requireRole(operator, Role.HANDLER);
        String effectiveRemark = (remark == null || remark.isBlank()) ? "已完成" : remark.trim();
        LocalDateTime completeTime = LocalDateTime.now();
        return changeStatus(id, operator.id(), WorkOrderStatus.DONE, effectiveRemark,
                uw -> uw.set(WorkOrder::getCompleteTime, completeTime),
                order -> order.setCompleteTime(completeTime));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder cancel(Long id, AuthUser operator, String reason) {
        requireAuth(operator);
        WorkOrder order = getOrThrow(id);
        if (operator.role() == Role.APPLICANT) {
            if (!operator.id().equals(order.getApplicantId())) {
                throw new BusinessException(403, "只能取消自己提交的工单");
            }
            if (order.getStatus() != WorkOrderStatus.SUBMITTED) {
                throw new BusinessException("申请人仅可取消待审核工单，当前状态：" + order.getStatus().getDesc());
            }
        } else if (operator.role() != Role.APPROVER) {
            throw new BusinessException(403, "处理员无权取消工单");
        }
        String effectiveReason = (reason == null || reason.isBlank()) ? "主动取消" : reason.trim();
        return changeStatus(order, operator.id(), WorkOrderStatus.CANCELLED, effectiveReason,
                uw -> uw.set(WorkOrder::getRejectReason, effectiveReason),
                o -> o.setRejectReason(effectiveReason));
    }

    @Override
    public WorkOrder getDetail(Long id, AuthUser viewer) {
        requireAuth(viewer);
        WorkOrder order = cacheService.getDetailById(id);
        if (order == null) {
            throw new BusinessException(404, "工单不存在");
        }
        assertReadable(order, viewer);
        return order;
    }

    @Override
    public PageResult<WorkOrder> pageList(long page, long size, String keyword,
                                          WorkOrderStatus status, Long applicantId, AuthUser viewer) {
        requireAuth(viewer);
        // 申请人强制隔离：只能分页查看自己的工单，防止水平越权
        Long effectiveApplicantId = viewer.role() == Role.APPLICANT ? viewer.id() : applicantId;
        return cacheService.pageList(page, size, keyword, status, effectiveApplicantId);
    }

    @Override
    public List<WorkOrderLog> logs(Long workOrderId, AuthUser viewer) {
        // 先校验工单存在且当前用户有查看权限
        getDetail(workOrderId, viewer);
        LambdaQueryWrapper<WorkOrderLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WorkOrderLog::getWorkOrderId, workOrderId)
                .orderByAsc(WorkOrderLog::getId);
        return logMapper.selectList(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public boolean deleteWorkOrder(Long id, AuthUser operator) {
        requireAuth(operator);
        WorkOrder order = getOrThrow(id);
        boolean isOwner = operator.id().equals(order.getApplicantId());
        if (!isOwner && operator.role() != Role.APPROVER) {
            throw new BusinessException(403, "只有申请人本人或审核员可以删除工单");
        }
        if (order.getStatus() != WorkOrderStatus.SUBMITTED
                && order.getStatus() != WorkOrderStatus.REJECTED
                && order.getStatus() != WorkOrderStatus.CANCELLED) {
            throw new BusinessException("只有待审核、已驳回或已取消的工单可以删除，当前状态："
                    + order.getStatus().getDesc());
        }
        return workOrderMapper.deleteById(id) > 0;
    }

    @Override
    public WorkOrderSummaryVO summary(AuthUser viewer) {
        requireAuth(viewer);
        LambdaQueryWrapper<WorkOrder> wrapper = new LambdaQueryWrapper<WorkOrder>()
                .select(WorkOrder::getStatus, WorkOrder::getSlaEscalated);
        if (viewer.role() == Role.APPLICANT) {
            wrapper.eq(WorkOrder::getApplicantId, viewer.id());
        }
        List<WorkOrder> orders = workOrderMapper.selectList(wrapper);
        long submitted = 0, approved = 0, assigned = 0, inProgress = 0,
                done = 0, rejected = 0, cancelled = 0, slaEscalated = 0;
        for (WorkOrder order : orders) {
            if (Boolean.TRUE.equals(order.getSlaEscalated())) {
                slaEscalated++;
            }
            if (order.getStatus() == null) {
                continue;
            }
            switch (order.getStatus()) {
                case SUBMITTED -> submitted++;
                case APPROVED -> approved++;
                case ASSIGNED -> assigned++;
                case IN_PROGRESS -> inProgress++;
                case DONE -> done++;
                case REJECTED -> rejected++;
                case CANCELLED -> cancelled++;
            }
        }
        return new WorkOrderSummaryVO(orders.size(), submitted, approved, assigned,
                inProgress, done, rejected, cancelled, slaEscalated);
    }

    // ---------- 私有方法 ----------

    private WorkOrder changeStatus(Long id, Long operatorId, WorkOrderStatus target, String remark,
                                   Consumer<LambdaUpdateWrapper<WorkOrder>> extraSet,
                                   Consumer<WorkOrder> memorySync) {
        return changeStatus(getOrThrow(id), operatorId, target, remark, extraSet, memorySync);
    }

    private WorkOrder changeStatus(WorkOrder order, Long operatorId, WorkOrderStatus target, String remark,
                                   Consumer<LambdaUpdateWrapper<WorkOrder>> extraSet,
                                   Consumer<WorkOrder> memorySync) {
        WorkOrderStatus from = order.getStatus();
        if (from == null) {
            throw new BusinessException("工单状态异常，无法流转");
        }
        if (!from.canTransitionTo(target)) {
            throw new BusinessException("状态不允许流转：" + from.getDesc() + " -> " + target.getDesc());
        }
        boolean handlerOnly = target == WorkOrderStatus.IN_PROGRESS || target == WorkOrderStatus.DONE;
        if (handlerOnly && !operatorId.equals(order.getHandlerId())) {
            throw new BusinessException(403, "只能处理指派给自己的工单");
        }

        int currentVersion = order.getVersion() == null ? 0 : order.getVersion();
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<WorkOrder> update = new LambdaUpdateWrapper<>();
        update.eq(WorkOrder::getId, order.getId())
                .eq(WorkOrder::getStatus, from)
                .eq(WorkOrder::getVersion, currentVersion)
                .set(WorkOrder::getStatus, target)
                .set(WorkOrder::getVersion, currentVersion + 1)
                .set(WorkOrder::getUpdateTime, now);
        if (handlerOnly) {
            update.eq(WorkOrder::getHandlerId, operatorId);
        }
        if (extraSet != null) {
            extraSet.accept(update);
        }
        if (workOrderMapper.update(null, update) == 0) {
            throw new BusinessException(409, "工单状态已变更，请刷新后重试");
        }

        order.setStatus(target);
        order.setVersion(currentVersion + 1);
        order.setUpdateTime(now);
        if (memorySync != null) {
            memorySync.accept(order);
        }
        writeLog(order.getId(), operatorId, from, target, remark);
        publishEvent(order.getId(), from, target, operatorId,
                order.getHandlerId(), order.getPriority(), 0L, remark, false);
        return order;
    }

    private WorkOrder getOrThrow(Long id) {
        WorkOrder order = workOrderMapper.selectById(id);
        if (order == null) {
            throw new BusinessException(404, "工单不存在");
        }
        return order;
    }

    private void assertReadable(WorkOrder order, AuthUser viewer) {
        if (viewer.role() == Role.APPLICANT && !viewer.id().equals(order.getApplicantId())) {
            throw new BusinessException(403, "无权限查看他人提交的工单");
        }
    }

    private void requireAuth(AuthUser user) {
        if (user == null || user.id() == null || user.role() == null) {
            throw new BusinessException(401, "未登录或令牌无效");
        }
    }

    private void requireRole(AuthUser user, Role expectedRole) {
        requireAuth(user);
        if (user.role() != expectedRole) {
            throw new BusinessException(403, "无权限：该操作需要" + expectedRole.getDesc() + "角色");
        }
    }

    private long resolveSlaSeconds(Priority priority) {
        AppProperties.Sla sla = appProperties.getSla();
        return switch (priority) {
            case URGENT -> Math.max(sla.getUrgentSeconds(), 1L);
            case HIGH -> Math.max(sla.getHighSeconds(), 1L);
            case NORMAL -> Math.max(sla.getNormalSeconds(), 1L);
            case LOW -> Math.max(sla.getLowSeconds(), 1L);
        };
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

    private void publishEvent(Long workOrderId, WorkOrderStatus from, WorkOrderStatus to,
                              Long operatorId, Long handlerId, Priority priority,
                              long slaDelayMillis, String remark, boolean scheduleSla) {
        eventPublisher.publishEvent(new WorkOrderEvent(
                UUID.randomUUID().toString(),
                workOrderId,
                from,
                to,
                operatorId,
                handlerId,
                priority,
                slaDelayMillis,
                remark,
                scheduleSla));
    }
}
