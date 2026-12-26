package com.example.workorder.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.common.BusinessException;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.dto.PageResult;
import com.example.workorder.entity.User;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.Role;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.UserMapper;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Consumer;

/**
 * 工单状态机与权限校验集中在这里，所有改状态的方法都走 changeStatus()：
 * 先校验角色与归属，再校验状态能不能转，最后用一条带状态条件的原子更新（CAS）
 * 改状态并在同一事务里写流转日志。
 *
 * <p>为什么用 CAS 而不是先查再 updateById：两个请求同时操作同一张工单时，
 * 先查后改会出现两个人都查到旧状态、都改成功、日志记两条的竞态。
 * CAS 把“当前状态必须是 from”写进 UPDATE 的 WHERE 条件，
 * 数据库层面保证只有一个请求能改成功，另一个更新行数为 0，直接报错让调用方刷新。
 *
 * <p>缓存策略（Spring Cache 注解，底层 Caffeine 本地缓存 / Redis 由配置切换）：
 * <ul>
 *   <li>读：getDetail 按工单 id 缓存详情；pageList 按规范化后的
 *       “页码+页大小+筛选条件”缓存一页列表（key 见 buildPageCacheKey）。</li>
 *   <li>写：create / 流转 / delete 后，失效对应工单的详情缓存，
 *       并把列表缓存整表清空（allEntries）。</li>
 * </ul>
 * 列表整表清的原因：一张工单改了状态，可能出现在很多个列表 key 里
 * （不同页码、状态筛选、关键字），没法精确算出要删哪几个；
 * 工单量不大时整表清最简单、不会留脏数据，代价是写后列表要重新查一次才再命中。
 * 数据量大了可改成给列表 key 加版本号、写时只递增版本号（见 README 演进规划）。
 *
 * <p>内部流转判断直查数据库，不走 getDetail 缓存，
 * 保证状态机判断用的永远是最新状态。
 */
@Service
public class WorkOrderServiceImpl implements WorkOrderService {

    private final WorkOrderMapper workOrderMapper;
    private final WorkOrderLogMapper logMapper;
    private final UserMapper userMapper;

    public WorkOrderServiceImpl(WorkOrderMapper workOrderMapper,
                                WorkOrderLogMapper logMapper,
                                UserMapper userMapper) {
        this.workOrderMapper = workOrderMapper;
        this.logMapper = logMapper;
        this.userMapper = userMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    // 新建工单会影响列表（多了一条），详情缓存还没有这条，不用清详情
    @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    public WorkOrder create(WorkOrder order, Long applicantId) {
        if (order == null || order.getTitle() == null || order.getTitle().isBlank()) {
            throw new BusinessException("标题不能为空");
        }
        if (order.getDescription() == null || order.getDescription().isBlank()) {
            throw new BusinessException("问题描述不能为空");
        }
        requireRole(applicantId, Role.APPLICANT);
        // 显式构造新对象，只抄允许客户端填写的字段：
        // 客户端伪造的 id / handlerId / rejectReason / completeTime 一律丢弃
        WorkOrder toSave = new WorkOrder();
        toSave.setTitle(order.getTitle().trim());
        toSave.setDescription(order.getDescription().trim());
        toSave.setCategory(order.getCategory());
        toSave.setLocation(order.getLocation());
        toSave.setPriority(order.getPriority() == null ? Priority.NORMAL : order.getPriority());
        toSave.setStatus(WorkOrderStatus.SUBMITTED);
        toSave.setApplicantId(applicantId);
        LocalDateTime now = LocalDateTime.now();
        toSave.setCreateTime(now);
        toSave.setUpdateTime(now);
        workOrderMapper.insert(toSave);
        writeLog(toSave.getId(), applicantId, null, WorkOrderStatus.SUBMITTED, "提交工单");
        return toSave;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder approve(Long id, Long operatorId, String remark) {
        requireRole(operatorId, Role.APPROVER);
        return changeStatus(id, operatorId, WorkOrderStatus.APPROVED, remark, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder reject(Long id, Long operatorId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("驳回必须写理由");
        }
        requireRole(operatorId, Role.APPROVER);
        // rejectReason 与状态合并进同一次 CAS 更新，不再二次 updateById
        return changeStatus(id, operatorId, WorkOrderStatus.REJECTED, reason,
                uw -> uw.set(WorkOrder::getRejectReason, reason),
                order -> order.setRejectReason(reason));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder assign(Long id, Long handlerId, Long operatorId) {
        if (handlerId == null) {
            throw new BusinessException("指派必须指定处理人");
        }
        requireRole(operatorId, Role.APPROVER);
        requireRole(handlerId, Role.HANDLER);
        // handlerId 与状态合并进同一次 CAS 更新，不再二次 updateById
        return changeStatus(id, operatorId, WorkOrderStatus.ASSIGNED, "指派给处理人 " + handlerId,
                uw -> uw.set(WorkOrder::getHandlerId, handlerId),
                order -> order.setHandlerId(handlerId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder start(Long id, Long operatorId) {
        requireRole(operatorId, Role.HANDLER);
        return changeStatus(id, operatorId, WorkOrderStatus.IN_PROGRESS, "开始处理", null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id"),
            @CacheEvict(value = CacheConfig.WORK_ORDER_LIST, allEntries = true)
    })
    public WorkOrder finish(Long id, Long operatorId, String remark) {
        requireRole(operatorId, Role.HANDLER);
        LocalDateTime completeTime = LocalDateTime.now();
        // completeTime 与状态合并进同一次 CAS 更新，不再二次 updateById
        return changeStatus(id, operatorId, WorkOrderStatus.DONE, remark,
                uw -> uw.set(WorkOrder::getCompleteTime, completeTime),
                order -> order.setCompleteTime(completeTime));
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
        return workOrderMapper.selectById(id);
    }

    /**
     * 分页列表走缓存。缓存 key 由 buildPageCacheKey 生成：
     * 先规范化 page/size/keyword（与方法体内的规范化完全一致），
     * 再用长度前缀拼接，避免不同条件拼出同一个 key 互相串扰。
     */
    @Override
    @Cacheable(value = CacheConfig.WORK_ORDER_LIST,
            key = "T(com.example.workorder.service.WorkOrderServiceImpl)"
                    + ".buildPageCacheKey(#page, #size, #keyword, #status, #applicantId)")
    public PageResult<WorkOrder> pageList(long page, long size, String keyword,
                                          WorkOrderStatus status, Long applicantId) {
        long normalizedPage = normalizePage(page);
        long normalizedSize = normalizeSize(size);
        String normalizedKeyword = normalizeKeyword(keyword);

        LambdaQueryWrapper<WorkOrder> wrapper = new LambdaQueryWrapper<>();
        if (!normalizedKeyword.isEmpty()) {
            // 关键字三个字段 OR 匹配，必须用 and(...) 包裹成一组：
            // 不包裹时 SQL 是 title LIKE ? OR description LIKE ? OR location LIKE ?
            // AND status = ? AND applicant_id = ?，AND 优先级高于 OR，
            // 状态/申请人过滤只作用于最后一个 OR 分支，等于筛选被绕过（越权看到别人的工单）
            wrapper.and(w -> w.like(WorkOrder::getTitle, normalizedKeyword)
                    .or().like(WorkOrder::getDescription, normalizedKeyword)
                    .or().like(WorkOrder::getLocation, normalizedKeyword));
        }
        if (status != null) {
            wrapper.eq(WorkOrder::getStatus, status);
        }
        if (applicantId != null) {
            wrapper.eq(WorkOrder::getApplicantId, applicantId);
        }
        wrapper.orderByDesc(WorkOrder::getId);
        Page<WorkOrder> result = workOrderMapper.selectPage(
                new Page<>(normalizedPage, normalizedSize), wrapper);
        return PageResult.from(result);
    }

    @Override
    public List<WorkOrderLog> logs(Long workOrderId) {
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
    public boolean deleteWorkOrder(Long id, Long operatorId) {
        WorkOrder order = getOrThrow(id);
        User operator = requireUser(operatorId);
        boolean isOwner = operatorId.equals(order.getApplicantId());
        if (!isOwner && operator.getRole() != Role.APPROVER) {
            throw new BusinessException(403, "只有申请人本人或审核员可以删除工单");
        }
        if (order.getStatus() != WorkOrderStatus.SUBMITTED
                && order.getStatus() != WorkOrderStatus.REJECTED) {
            throw new BusinessException("只有待审核或已驳回的工单可以删除，当前状态："
                    + order.getStatus().getDesc());
        }
        // 逻辑删除：deleteById 实际执行 UPDATE ... SET deleted = 1
        return workOrderMapper.deleteById(id) > 0;
    }

    // ---------- 缓存 key 与参数规范化 ----------

    /**
     * 列表缓存 key：先规范化，再把每段写成“长度:内容”后拼接。
     * 长度前缀保证无碰撞：keyword=null（空段）与 keyword="null"（4:null）不同，
     * keyword="a:SUBMITTED"+status=null 与 keyword="a"+status=SUBMITTED 也不同。
     * 静态方法供 @Cacheable 的 SpEL 调用，也方便单元测试直接验证。
     */
    public static String buildPageCacheKey(long page, long size, String keyword,
                                           WorkOrderStatus status, Long applicantId) {
        StringBuilder key = new StringBuilder();
        appendSegment(key, String.valueOf(normalizePage(page)));
        appendSegment(key, String.valueOf(normalizeSize(size)));
        appendSegment(key, normalizeKeyword(keyword));
        appendSegment(key, status == null ? "" : status.name());
        appendSegment(key, applicantId == null ? "" : applicantId.toString());
        return key.toString();
    }

    private static void appendSegment(StringBuilder key, String segment) {
        key.append(segment.length()).append(':').append(segment).append('|');
    }

    private static long normalizePage(long page) {
        return Math.max(page, 1L);
    }

    private static long normalizeSize(long size) {
        if (size < 1) {
            return 10L;
        }
        return Math.min(size, 100L);
    }

    private static String normalizeKeyword(String keyword) {
        return keyword == null ? "" : keyword.trim();
    }

    // ---------- 私有方法：状态流转的唯一入口 ----------

    /**
     * 状态流转唯一入口：校验状态机与处理人归属后，用一条 CAS 更新改状态，
     * 同事务写流转日志。
     *
     * @param extraSet   需要与状态合并进同一次更新的字段（如 rejectReason），可为 null
     * @param memorySync CAS 成功后同步内存对象的字段，与 extraSet 对应，可为 null
     */
    private WorkOrder changeStatus(Long id, Long operatorId, WorkOrderStatus target, String remark,
                                   Consumer<LambdaUpdateWrapper<WorkOrder>> extraSet,
                                   Consumer<WorkOrder> memorySync) {
        WorkOrder order = getOrThrow(id);
        WorkOrderStatus from = order.getStatus();
        if (from == null) {
            throw new BusinessException("工单状态异常，无法流转");
        }
        if (!from.canTransitionTo(target)) {
            throw new BusinessException("状态不允许流转：" + from.getDesc() + " -> " + target.getDesc());
        }
        // 开始处理/完成只能由该工单的处理人本人操作
        boolean handlerOnly = target == WorkOrderStatus.IN_PROGRESS || target == WorkOrderStatus.DONE;
        if (handlerOnly && !operatorId.equals(order.getHandlerId())) {
            throw new BusinessException(403, "只能处理指派给自己的工单");
        }

        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<WorkOrder> update = new LambdaUpdateWrapper<>();
        update.eq(WorkOrder::getId, id)
                .eq(WorkOrder::getStatus, from)
                .set(WorkOrder::getStatus, target)
                .set(WorkOrder::getUpdateTime, now);
        if (handlerOnly) {
            // 归属校验同时写进 CAS 条件，防并发下处理人被改掉后仍能操作
            update.eq(WorkOrder::getHandlerId, operatorId);
        }
        if (extraSet != null) {
            extraSet.accept(update);
        }
        int updated = workOrderMapper.update(null, update);
        if (updated == 0) {
            // 状态已被并发请求改掉：不写日志，整事务回滚
            throw new BusinessException(409, "工单状态已变更，请刷新后重试");
        }

        order.setStatus(target);
        order.setUpdateTime(now);
        if (memorySync != null) {
            memorySync.accept(order);
        }
        writeLog(id, operatorId, from, target, remark);
        return order;
    }

    private WorkOrder getOrThrow(Long id) {
        // 直查数据库（不走缓存）：流转判断必须用最新状态
        WorkOrder order = workOrderMapper.selectById(id);
        if (order == null) {
            throw new BusinessException(404, "工单不存在");
        }
        return order;
    }

    /** 校验用户存在且角色相符，不符抛 403。 */
    private User requireRole(Long userId, Role expectedRole) {
        User user = requireUser(userId);
        if (user.getRole() != expectedRole) {
            throw new BusinessException(403,
                    "无权限：该操作需要" + expectedRole.getDesc() + "角色");
        }
        return user;
    }

    private User requireUser(Long userId) {
        if (userId == null) {
            throw new BusinessException(403, "操作人不能为空");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(403, "操作人不存在");
        }
        return user;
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
