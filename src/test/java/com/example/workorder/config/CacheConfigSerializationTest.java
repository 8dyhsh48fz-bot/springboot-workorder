package com.example.workorder.config;

import com.example.workorder.dto.PageResult;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Redis 缓存序列化往返测试：直接用 CacheConfig 构建的序列化器，
 * 不启动 Redis。验证 WorkOrder（含 LocalDateTime、枚举）与
 * PageResult&lt;WorkOrder&gt; 序列化后再反序列化，类型与字段完全还原。
 */
@DisplayName("CacheConfig Redis 序列化往返")
class CacheConfigSerializationTest {

    private final GenericJackson2JsonRedisSerializer serializer =
            CacheConfig.redisValueSerializer();

    private WorkOrder sampleOrder() {
        WorkOrder order = new WorkOrder();
        order.setId(1L);
        order.setTitle("信息楼302电脑无法开机");
        order.setDescription("按电源没反应，指示灯不亮");
        order.setCategory("设备");
        order.setLocation("信息楼302");
        order.setPriority(Priority.HIGH);
        order.setStatus(WorkOrderStatus.IN_PROGRESS);
        order.setApplicantId(1L);
        order.setHandlerId(3L);
        order.setCreateTime(LocalDateTime.of(2026, 12, 27, 9, 30, 15));
        order.setUpdateTime(LocalDateTime.of(2026, 12, 27, 10, 5, 0));
        return order;
    }

    @Test
    @DisplayName("WorkOrder 往返：LocalDateTime 与枚举完整还原")
    void workOrderRoundTrip() {
        WorkOrder original = sampleOrder();

        byte[] bytes = serializer.serialize(original);
        assertNotNull(bytes);
        String json = new String(bytes, StandardCharsets.UTF_8);
        // 时间存 ISO 字符串而不是时间戳，redis-cli 里可读
        assertTrue(json.contains("2026-12-27T09:30:15"), json);

        Object restored = serializer.deserialize(bytes);
        WorkOrder result = assertInstanceOf(WorkOrder.class, restored);
        assertEquals(original.getId(), result.getId());
        assertEquals(original.getTitle(), result.getTitle());
        assertEquals(original.getDescription(), result.getDescription());
        assertEquals(original.getCategory(), result.getCategory());
        assertEquals(original.getLocation(), result.getLocation());
        assertEquals(Priority.HIGH, result.getPriority());
        assertEquals(WorkOrderStatus.IN_PROGRESS, result.getStatus());
        assertEquals(1L, result.getApplicantId());
        assertEquals(3L, result.getHandlerId());
        assertEquals(original.getCreateTime(), result.getCreateTime());
        assertEquals(original.getUpdateTime(), result.getUpdateTime());
    }

    @Test
    @DisplayName("PageResult<WorkOrder> 往返：分页字段与列表元素类型完整还原")
    void pageResultRoundTrip() {
        WorkOrder first = sampleOrder();
        WorkOrder second = sampleOrder();
        second.setId(2L);
        second.setStatus(WorkOrderStatus.SUBMITTED);
        second.setHandlerId(null);
        PageResult<WorkOrder> original = new PageResult<>(1L, 10L, 2L, 1L, List.of(first, second));

        byte[] bytes = serializer.serialize(original);
        assertNotNull(bytes);

        Object restored = serializer.deserialize(bytes);
        @SuppressWarnings("unchecked")
        PageResult<WorkOrder> result = assertInstanceOf(PageResult.class, restored);
        assertEquals(1L, result.current());
        assertEquals(10L, result.size());
        assertEquals(2L, result.total());
        assertEquals(1L, result.pages());
        assertEquals(2, result.records().size());
        // 列表元素必须还原成 WorkOrder，而不是 LinkedHashMap
        assertInstanceOf(WorkOrder.class, result.records().get(0));
        assertEquals(WorkOrderStatus.IN_PROGRESS, result.records().get(0).getStatus());
        assertEquals(2L, result.records().get(1).getId());
        assertEquals(WorkOrderStatus.SUBMITTED, result.records().get(1).getStatus());
        assertEquals(first.getCreateTime(), result.records().get(1).getCreateTime());
    }
}
