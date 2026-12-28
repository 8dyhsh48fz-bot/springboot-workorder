package com.example.workorder.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.dto.PageResult;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.WorkOrderMapper;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * 工单读缓存层：独立 Bean 持有 @Cacheable，
 * 既避免同类中 this 调用导致 Spring AOP 缓存失效，又允许在缓存命中后再执行权限/归属校验。
 */
@Service
public class WorkOrderCacheService {

    private final WorkOrderMapper workOrderMapper;

    public WorkOrderCacheService(WorkOrderMapper workOrderMapper) {
        this.workOrderMapper = workOrderMapper;
    }

    @Cacheable(value = CacheConfig.WORK_ORDER_DETAIL, key = "#id", unless = "#result == null")
    public WorkOrder getDetailById(Long id) {
        return workOrderMapper.selectById(id);
    }

    @Cacheable(value = CacheConfig.WORK_ORDER_LIST,
            key = "T(com.example.workorder.service.WorkOrderCacheService)"
                    + ".buildPageCacheKey(#page, #size, #keyword, #status, #applicantId)")
    public PageResult<WorkOrder> pageList(long page, long size, String keyword,
                                          WorkOrderStatus status, Long applicantId) {
        long normalizedPage = normalizePage(page);
        long normalizedSize = normalizeSize(size);
        String normalizedKeyword = normalizeKeyword(keyword);

        LambdaQueryWrapper<WorkOrder> wrapper = new LambdaQueryWrapper<>();
        if (!normalizedKeyword.isEmpty()) {
            // 三个 LIKE 的 OR 组必须包在 and(...) 内，否则 AND 优先级高于 OR 会导致过滤绕过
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

    /** 长度前缀拼接列表缓存 key，消除 null / "null" / 含冒号关键字碰撞。 */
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
}
