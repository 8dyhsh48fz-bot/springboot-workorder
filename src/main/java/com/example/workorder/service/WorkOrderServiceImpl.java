package com.example.workorder.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.workorder.common.BusinessException;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 状态机集中在这里：所有改状态的方法都走 changeStatus()，
 * 先校验能不能转，再改状态、记日志。两个写库动作包在一个事务里，
 * 一个失败就一起回滚，不会出现“状态改了、日志没记”的脏数据。
 *
 * <p>缓存策略（Spring Cache 注解，底层 simple 本地缓存 / Redis 由配置切换）：
 * <ul>
 *   <li>读：getDetail 按工单 id 缓存详情；pageList 按“页码+页大小+筛选条件”缓存一页列表。</li>
 *   <li>写：create / 流转 / delete 后，失效对应工单的详情缓存，
 *       并把列表缓存整表清空（allEntries）。</li>
 * </ul>
 * 为什么列表要整表清：列表的 key 是筛选条件的组合，一张工单改了状态，
 * 可能出现在很多个不同的列表 key 里（不同页码、不同状态筛选、不同关键字），
 * 没法精确算出要删哪几个 key。工单量不大时整表清最简单、不会留脏数据，
 * 代价是写操作后列表缓存命中率暂时下降，重新查一次就又缓存上了。
 * 数据量真的大了，可以改成给列表 key 加版本号、写时只递增版本号。
 *
 * <p>注意：内部流转判断走 getById 直查数据库，不走 getDetail 缓存，
 * 保证状态机判断用的永远是最新状态，不会拿旧缓存误判能不能流转。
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
    // 新建工单会影响列表（多了一条），详情缓存还没有这条，不用清详情
    @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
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
            order.setPriority(Priority.NORMAL);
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
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder approve(Long id, Long operatorId, String remark) {
        return changeStatus(id, operatorId, WorkOrderStatus.APPROVED, remark);
    }

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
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
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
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
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder start(Long id, Long operatorId) {
        return changeStatus(id, operatorId, WorkOrderStatus.IN_PROGRESS, "开始处理");
    }

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder finish(Long id, Long operatorId, String remark) {
        WorkOrder order = changeStatus(id, operatorId, WorkOrderStatus.DONE, remark);
        order.setCompleteTime(LocalDateTime.now());
        updateById(order);
        return order;
    }

    /**
     * 查详情走缓存：第一次查库并把结果存进缓存，之后同一 id 直接拿缓存，
     * 直到这张工单被流转/删除时缓存被失效（见上面的 @CacheEvict）。
     * unless = "#result == null"：工单不存在时不缓存空结果，
     * 免得“先查了个不存在的 id，后来真建了这条却一直查不到”。
     * 代价是反复查不存在的 id 会每次打到数据库（缓存穿透），
     * 本项目 id 是自增的、量不大，先这样取舍；量大时可改成缓存空值+短 TTL。
     */
    @Override
    @Cacheable(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id", unless = "#result == null")
    public WorkOrder getDetail(Long id) {
        return getById(id);
    }

    /**
     * 分页列表走缓存：key 把全部查询条件拼进去，
     * 条件不同就是不同的缓存，互不串扰。keyword/status/applicantId 为 null 时
     * SpEL 拼出来是字符串 "null"，同样能区分“没传这个条件”。
     */
    @Override
    @Cacheable(value = CacheConfig.WORK_ORDER_LIST,
            key = "#page + ':' + #size + ':' + #keyword + ':' + #status + ':' + #applicantId")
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

    @Override
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public boolean deleteWorkOrder(Long id) {
        getOrThrow(id); // 不存在直接抛业务异常，不做无声删除
        return removeById(id);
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
        // 直查数据库（不走缓存）：流转判断必须用最新状态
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
