package com.example.workorder.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.workorder.entity.MqConsumedEvent;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.MqConsumedEventMapper;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("SlaEscalationService SLA 超时升级与幂等消费")
class SlaEscalationServiceTest {

    @Mock
    private WorkOrderMapper workOrderMapper;
    @Mock
    private WorkOrderLogMapper logMapper;
    @Mock
    private MqConsumedEventMapper consumedEventMapper;

    private SlaEscalationService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkOrder.class);
        TableInfoHelper.initTableInfo(assistant, MqConsumedEvent.class);
    }

    @BeforeEach
    void setUp() {
        service = new SlaEscalationService(workOrderMapper, logMapper, consumedEventMapper);
    }

    @Test
    @DisplayName("待审核工单超时：CAS 升级为 URGENT 并记录系统审计日志")
    void escalatesSubmittedOrder() {
        WorkOrder order = new WorkOrder();
        order.setId(1L);
        order.setStatus(WorkOrderStatus.SUBMITTED);
        order.setPriority(Priority.NORMAL);
        order.setSlaEscalated(false);
        order.setVersion(0);
        when(workOrderMapper.selectById(1L)).thenReturn(order);
        when(workOrderMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        boolean escalated = service.handleTimeout("evt-1", 1L);

        assertTrue(escalated);
        verify(consumedEventMapper).insert(any(MqConsumedEvent.class));
        ArgumentCaptor<WorkOrderLog> logCaptor = ArgumentCaptor.forClass(WorkOrderLog.class);
        verify(logMapper).insert(logCaptor.capture());
        assertNull(logCaptor.getValue().getOperatorId());
        assertEquals(WorkOrderStatus.SUBMITTED, logCaptor.getValue().getToStatus());
        assertTrue(logCaptor.getValue().getRemark().contains("SLA超时自动升级"));
    }

    @Test
    @DisplayName("重复 eventId 投递直接幂等跳过，不改库不写日志")
    void duplicateEventIdSkipped() {
        when(consumedEventMapper.selectById("SLA_TIMEOUT:evt-dup")).thenReturn(new MqConsumedEvent());

        boolean escalated = service.handleTimeout("evt-dup", 1L);

        assertFalse(escalated);
        verify(workOrderMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(logMapper, never()).insert(any(WorkOrderLog.class));
    }

    @Test
    @DisplayName("已开始处理或已完结工单不触发 SLA 升级")
    void inProgressOrderNotEscalated() {
        WorkOrder order = new WorkOrder();
        order.setId(1L);
        order.setStatus(WorkOrderStatus.IN_PROGRESS);
        order.setSlaEscalated(false);
        when(workOrderMapper.selectById(1L)).thenReturn(order);

        boolean escalated = service.handleTimeout("evt-2", 1L);

        assertFalse(escalated);
        verify(workOrderMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(logMapper, never()).insert(any(WorkOrderLog.class));
    }
}
