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

@DisplayName("CacheConfig Redis 序列化往返")
class CacheConfigSerializationTest {

    private final GenericJackson2JsonRedisSerializer serializer =
            CacheConfig.redisValueSerializer();

    private WorkOrder sampleOrder() {
        WorkOrder order = new WorkOrder();
        order.setId(1L);
        order.setTitle("信息楼302设备无法开机");
        order.setDescription("按电源没反应，指示灯不亮");
        order.setCategory("设备");
        order.setLocation("信息楼302");
        order.setPriority(Priority.HIGH);
        order.setStatus(WorkOrderStatus.IN_PROGRESS);
        order.setApplicantId(1L);
        order.setHandlerId(3L);
        order.setSlaDeadline(LocalDateTime.of(2026, 12, 28, 11, 0, 0));
        order.setSlaEscalated(true);
        order.setEscalatedAt(LocalDateTime.of(2026, 12, 28, 10, 45, 0));
        order.setVersion(2);
        order.setCreateTime(LocalDateTime.of(2026, 12, 28, 9, 30, 15));
        order.setUpdateTime(LocalDateTime.of(2026, 12, 28, 10, 5, 0));
        return order;
    }

    @Test
    @DisplayName("WorkOrder 往返：LocalDateTime、SLA 字段、乐观锁版本号与枚举完整还原")
    void workOrderRoundTrip() {
        WorkOrder original = sampleOrder();

        byte[] bytes = serializer.serialize(original);
        assertNotNull(bytes);
        String json = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(json.contains("2026-12-28T09:30:15"), json);

        Object restored = serializer.deserialize(bytes);
        WorkOrder result = assertInstanceOf(WorkOrder.class, restored);
        assertEquals(original.getId(), result.getId());
        assertEquals(Priority.HIGH, result.getPriority());
        assertEquals(WorkOrderStatus.IN_PROGRESS, result.getStatus());
        assertEquals(Boolean.TRUE, result.getSlaEscalated());
        assertEquals(2, result.getVersion());
        assertEquals(original.getSlaDeadline(), result.getSlaDeadline());
        assertEquals(original.getEscalatedAt(), result.getEscalatedAt());
        assertEquals(original.getCreateTime(), result.getCreateTime());
    }

    @Test
    @DisplayName("PageResult<WorkOrder> 往返：分页字段与元素类型完整还原")
    void pageResultRoundTrip() {
        WorkOrder first = sampleOrder();
        WorkOrder second = sampleOrder();
        second.setId(2L);
        second.setStatus(WorkOrderStatus.SUBMITTED);
        second.setHandlerId(null);
        PageResult<WorkOrder> original = new PageResult<>(1L, 10L, 2L, 1L, List.of(first, second));

        byte[] bytes = serializer.serialize(original);
        Object restored = serializer.deserialize(bytes);
        @SuppressWarnings("unchecked")
        PageResult<WorkOrder> result = assertInstanceOf(PageResult.class, restored);
        assertEquals(2, result.records().size());
        assertInstanceOf(WorkOrder.class, result.records().get(0));
        assertEquals(WorkOrderStatus.SUBMITTED, result.records().get(1).getStatus());
    }
}
