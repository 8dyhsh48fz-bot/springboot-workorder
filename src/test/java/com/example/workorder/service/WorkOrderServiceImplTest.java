package com.example.workorder.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.common.BusinessException;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * WorkOrderService 状态机单元测试（JUnit 5 + Mockito）。
 *
 * <p>不连真实数据库：两个 Mapper 都是 Mock（假的），
 * “查工单”时返回我们手工造好的对象，“写库”时只记录被调用过。
 * 这样测的是纯业务规则：合法流转能不能走通、非法流转有没有被拦下。
 * 跑法：mvn test
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("WorkOrderService 状态机")
class WorkOrderServiceImplTest {

    /** 假的工单 Mapper：ServiceImpl 内部的 save/getById/updateById 最终都调它。 */
    @Mock
    private WorkOrderMapper workOrderMapper;

    /** 假的日志 Mapper：每次流转写一条流转记录。 */
    @Mock
    private WorkOrderLogMapper logMapper;

    private WorkOrderServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new WorkOrderServiceImpl(logMapper);
        // ServiceImpl 的 baseMapper 字段平时由 Spring 注入，单元测试里手动塞进 Mock。
        // 不塞的话 getById/save 等方法会因为 baseMapper 为 null 抛空指针。
        ReflectionTestUtils.setField(service, "baseMapper", workOrderMapper);
    }

    /** 造一张指定状态的工单，并让 Mock 的 selectById 查它时返回这张。 */
    private WorkOrder givenOrder(WorkOrderStatus status) {
        WorkOrder order = new WorkOrder();
        order.setId(1L);
        order.setTitle("信息楼302电脑无法开机");
        order.setDescription("按电源没反应");
        order.setStatus(status);
        order.setApplicantId(1L);
        when(workOrderMapper.selectById(1L)).thenReturn(order);
        return order;
    }

    @Nested
    @DisplayName("合法流转")
    class LegalTransitions {

        @Test
        @DisplayName("创建工单：初始状态 SUBMITTED，默认优先级 NORMAL，并写一条提交日志")
        void create() {
            // 模拟数据库自增主键：insert 时把 id 回填到对象上（真 MyBatis-Plus 就是这么干的）
            when(workOrderMapper.insert(any(WorkOrder.class))).thenAnswer(invocation -> {
                WorkOrder toInsert = invocation.getArgument(0);
                toInsert.setId(99L);
                return 1;
            });

            WorkOrder order = new WorkOrder();
            order.setTitle("实验室空调不制冷");
            order.setDescription("开了一小时还是热风");

            WorkOrder created = service.create(order, 1L);

            assertEquals(99L, created.getId());
            assertEquals(WorkOrderStatus.SUBMITTED, created.getStatus());
            assertEquals(Priority.NORMAL, created.getPriority());
            assertEquals(1L, created.getApplicantId());

            ArgumentCaptor<WorkOrderLog> logCaptor = ArgumentCaptor.forClass(WorkOrderLog.class);
            verify(logMapper).insert(logCaptor.capture());
            assertEquals(99L, logCaptor.getValue().getWorkOrderId());
            assertEquals(WorkOrderStatus.SUBMITTED, logCaptor.getValue().getToStatus());
        }

        @Test
        @DisplayName("审核通过：SUBMITTED -> APPROVED")
        void approve() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            WorkOrder result = service.approve(1L, 2L, "情况属实");

            assertEquals(WorkOrderStatus.APPROVED, result.getStatus());
            verify(workOrderMapper, atLeastOnce()).updateById(any(WorkOrder.class));
            verify(logMapper).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("驳回：SUBMITTED -> REJECTED，并保存驳回理由")
        void reject() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            WorkOrder result = service.reject(1L, 2L, "描述不清，请补充照片");

            assertEquals(WorkOrderStatus.REJECTED, result.getStatus());
            assertEquals("描述不清，请补充照片", result.getRejectReason());
            verify(logMapper).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("指派：APPROVED -> ASSIGNED，并保存处理人")
        void assign() {
            givenOrder(WorkOrderStatus.APPROVED);

            WorkOrder result = service.assign(1L, 3L, 2L);

            assertEquals(WorkOrderStatus.ASSIGNED, result.getStatus());
            assertEquals(3L, result.getHandlerId());
            verify(logMapper).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("开始处理：ASSIGNED -> IN_PROGRESS")
        void start() {
            givenOrder(WorkOrderStatus.ASSIGNED);

            WorkOrder result = service.start(1L, 3L);

            assertEquals(WorkOrderStatus.IN_PROGRESS, result.getStatus());
            verify(logMapper).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("完成：IN_PROGRESS -> DONE，并记录完成时间")
        void finish() {
            givenOrder(WorkOrderStatus.IN_PROGRESS);

            WorkOrder result = service.finish(1L, 3L, "已更换电源");

            assertEquals(WorkOrderStatus.DONE, result.getStatus());
            assertNotNull(result.getCompleteTime());
            verify(logMapper).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("全流程：提交后一路走到 DONE，日志顺序正确")
        void fullFlow() {
            // selectById 每次都返回同一个对象，状态在它身上一步步变，
            // 模拟真实场景里查库拿到最新状态
            givenOrder(WorkOrderStatus.SUBMITTED);

            service.approve(1L, 2L, "情况属实");
            service.assign(1L, 3L, 2L);
            service.start(1L, 3L);
            WorkOrder result = service.finish(1L, 3L, "已修好");

            assertEquals(WorkOrderStatus.DONE, result.getStatus());
            assertEquals(3L, result.getHandlerId());

            ArgumentCaptor<WorkOrderLog> logCaptor = ArgumentCaptor.forClass(WorkOrderLog.class);
            verify(logMapper, times(4)).insert(logCaptor.capture());
            List<WorkOrderStatus> toStatuses = logCaptor.getAllValues().stream()
                    .map(WorkOrderLog::getToStatus)
                    .toList();
            assertEquals(
                    List.of(WorkOrderStatus.APPROVED, WorkOrderStatus.ASSIGNED,
                            WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.DONE),
                    toStatuses);
        }
    }

    @Nested
    @DisplayName("非法流转：应抛 BusinessException，且不写库、不写日志")
    class IllegalTransitions {

        @Test
        @DisplayName("待审核直接指派（跳过审核）被拦")
        void assignBeforeApprove() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.assign(1L, 3L, 2L));

            assertTrue(e.getMessage().contains("状态不允许流转"));
            verify(workOrderMapper, never()).updateById(any(WorkOrder.class));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("待审核直接完成（跳过全部中间步骤）被拦")
        void finishBeforeStart() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            assertThrows(BusinessException.class, () -> service.finish(1L, 3L, "修好了"));
            verify(workOrderMapper, never()).updateById(any(WorkOrder.class));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("已审核还没指派就开始处理被拦")
        void startBeforeAssign() {
            givenOrder(WorkOrderStatus.APPROVED);

            assertThrows(BusinessException.class, () -> service.start(1L, 3L));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("已驳回是终态，不能再审核")
        void approveAfterReject() {
            givenOrder(WorkOrderStatus.REJECTED);

            assertThrows(BusinessException.class, () -> service.approve(1L, 2L, "再审一次"));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("已完成是终态，不能再流转")
        void transitionAfterDone() {
            givenOrder(WorkOrderStatus.DONE);

            assertThrows(BusinessException.class, () -> service.start(1L, 3L));
            assertThrows(BusinessException.class, () -> service.approve(1L, 2L, "重开"));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("工单不存在时流转抛业务异常")
        void orderNotFound() {
            when(workOrderMapper.selectById(404L)).thenReturn(null);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.approve(404L, 2L, "审核"));

            assertTrue(e.getMessage().contains("工单不存在"));
        }
    }

    @Nested
    @DisplayName("参数校验")
    class Validation {

        @Test
        @DisplayName("标题为空不能创建")
        void createBlankTitle() {
            WorkOrder order = new WorkOrder();
            order.setTitle("  ");
            order.setDescription("有描述");

            assertThrows(BusinessException.class, () -> service.create(order, 1L));
            verify(workOrderMapper, never()).insert(any(WorkOrder.class));
        }

        @Test
        @DisplayName("申请人为空不能创建")
        void createWithoutApplicant() {
            WorkOrder order = new WorkOrder();
            order.setTitle("标题");
            order.setDescription("描述");

            assertThrows(BusinessException.class, () -> service.create(order, null));
            verify(workOrderMapper, never()).insert(any(WorkOrder.class));
        }

        @Test
        @DisplayName("驳回不写理由被拦")
        void rejectWithoutReason() {
            assertThrows(BusinessException.class, () -> service.reject(1L, 2L, ""));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("指派不指定处理人被拦")
        void assignWithoutHandler() {
            assertThrows(BusinessException.class, () -> service.assign(1L, null, 2L));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }
    }

    @Nested
    @DisplayName("查询与删除")
    class QueryAndDelete {

        @Test
        @DisplayName("查详情返回工单（缓存注解在无 Spring 容器时不生效，直查 Mapper）")
        void getDetail() {
            WorkOrder order = givenOrder(WorkOrderStatus.SUBMITTED);

            assertSame(order, service.getDetail(1L));
        }

        @Test
        @DisplayName("分页查询把条件组装好后交给 Mapper")
        void pageList() {
            Page<WorkOrder> fakePage = new Page<>(1, 10);
            fakePage.setTotal(1);
            // selectPage 是泛型方法，用 doReturn 避免泛型推断问题
            doReturn(fakePage).when(workOrderMapper).selectPage(any(Page.class), any());

            Page<WorkOrder> result = service.pageList(1, 10, "电脑", WorkOrderStatus.SUBMITTED, 1L);

            assertEquals(1, result.getTotal());
            verify(workOrderMapper).selectPage(any(Page.class), any());
        }

        @Test
        @DisplayName("删除存在的工单成功")
        void deleteExisting() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            when(workOrderMapper.deleteById(1L)).thenReturn(1);

            assertTrue(service.deleteWorkOrder(1L));
            verify(workOrderMapper).deleteById(1L);
        }

        @Test
        @DisplayName("删除不存在的工单抛业务异常")
        void deleteNotFound() {
            when(workOrderMapper.selectById(404L)).thenReturn(null);

            assertThrows(BusinessException.class, () -> service.deleteWorkOrder(404L));
            // BaseMapper 有 deleteById(Serializable) 和 deleteById(实体) 两个重载，
            // any() 不带类型会歧义，所以写明 Long
            verify(workOrderMapper, never()).deleteById(any(Long.class));
        }
    }
}
