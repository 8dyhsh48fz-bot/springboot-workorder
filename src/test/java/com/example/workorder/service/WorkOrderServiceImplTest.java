package com.example.workorder.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.common.BusinessException;
import com.example.workorder.config.AppProperties;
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
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("WorkOrderService 状态机、权限、CAS 与取消")
class WorkOrderServiceImplTest {

    private static final AuthUser APPLICANT = new AuthUser(1L, "applicant", "报修用户A", Role.APPLICANT);
    private static final AuthUser OTHER_APPLICANT = new AuthUser(9L, "applicant2", "报修用户E", Role.APPLICANT);
    private static final AuthUser APPROVER = new AuthUser(2L, "approver", "审核专员B", Role.APPROVER);
    private static final AuthUser HANDLER = new AuthUser(3L, "handler", "维修工程师C", Role.HANDLER);
    private static final AuthUser OTHER_HANDLER = new AuthUser(4L, "handler2", "维修工程师D", Role.HANDLER);
    private static final Long ORDER_ID = 1L;

    @Mock
    private WorkOrderMapper workOrderMapper;
    @Mock
    private WorkOrderLogMapper logMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private WorkOrderCacheService cacheService;
    private WorkOrderServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkOrder.class);
        TableInfoHelper.initTableInfo(assistant, WorkOrderLog.class);
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        cacheService = new WorkOrderCacheService(workOrderMapper);
        service = new WorkOrderServiceImpl(
                workOrderMapper, logMapper, userMapper,
                cacheService, eventPublisher, new AppProperties());
        stubUser(APPLICANT.id(), Role.APPLICANT);
        stubUser(APPROVER.id(), Role.APPROVER);
        stubUser(HANDLER.id(), Role.HANDLER);
        stubUser(OTHER_HANDLER.id(), Role.HANDLER);
        when(workOrderMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
    }

    private void stubUser(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        when(userMapper.selectById(id)).thenReturn(user);
    }

    private WorkOrder givenOrder(WorkOrderStatus status) {
        WorkOrder order = new WorkOrder();
        order.setId(ORDER_ID);
        order.setTitle("信息楼302设备无法开机");
        order.setDescription("按电源没反应");
        order.setStatus(status);
        order.setPriority(Priority.NORMAL);
        order.setApplicantId(APPLICANT.id());
        order.setVersion(0);
        order.setSlaEscalated(false);
        if (status == WorkOrderStatus.ASSIGNED
                || status == WorkOrderStatus.IN_PROGRESS
                || status == WorkOrderStatus.DONE) {
            order.setHandlerId(HANDLER.id());
        }
        when(workOrderMapper.selectById(ORDER_ID)).thenReturn(order);
        return order;
    }

    private void assertSingleLog(Long operatorId, WorkOrderStatus from,
                                 WorkOrderStatus to, String remark) {
        ArgumentCaptor<WorkOrderLog> captor = ArgumentCaptor.forClass(WorkOrderLog.class);
        verify(logMapper, times(1)).insert(captor.capture());
        WorkOrderLog log = captor.getValue();
        assertEquals(ORDER_ID, log.getWorkOrderId());
        assertEquals(operatorId, log.getOperatorId());
        assertEquals(from, log.getFromStatus());
        assertEquals(to, log.getToStatus());
        assertEquals(remark, log.getRemark());
    }

    private void assertNoWriteNoLog() {
        verify(workOrderMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(logMapper, never()).insert(any(WorkOrderLog.class));
    }

    @Nested
    @DisplayName("合法流转")
    class LegalTransitions {

        @Test
        @DisplayName("创建工单：初始 SUBMITTED、默认 NORMAL、计算 SLA 截止时间并发布延迟事件")
        void create() {
            when(workOrderMapper.insert(any(WorkOrder.class))).thenAnswer(inv -> {
                WorkOrder toInsert = inv.getArgument(0);
                toInsert.setId(99L);
                return 1;
            });

            WorkOrder created = service.create(
                    new CreateWorkOrderRequest("实验室空调不制冷", "开了一小时还是热风", "设备", "实验楼201", null),
                    APPLICANT);

            assertEquals(99L, created.getId());
            assertEquals(WorkOrderStatus.SUBMITTED, created.getStatus());
            assertEquals(Priority.NORMAL, created.getPriority());
            assertEquals(APPLICANT.id(), created.getApplicantId());
            assertEquals(0, created.getVersion());
            assertFalse(created.getSlaEscalated());
            assertNotNull(created.getSlaDeadline());

            ArgumentCaptor<WorkOrderLog> logCaptor = ArgumentCaptor.forClass(WorkOrderLog.class);
            verify(logMapper, times(1)).insert(logCaptor.capture());
            assertNull(logCaptor.getValue().getFromStatus());
            assertEquals(WorkOrderStatus.SUBMITTED, logCaptor.getValue().getToStatus());

            ArgumentCaptor<WorkOrderEvent> eventCaptor = ArgumentCaptor.forClass(WorkOrderEvent.class);
            verify(eventPublisher, times(1)).publishEvent(eventCaptor.capture());
            assertTrue(eventCaptor.getValue().scheduleSla());
            assertEquals(99L, eventCaptor.getValue().workOrderId());
        }

        @Test
        @DisplayName("审核通过：SUBMITTED -> APPROVED，CAS 更新恰好 1 次，version+1")
        void approve() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            WorkOrder result = service.approve(ORDER_ID, APPROVER, "情况属实");

            assertEquals(WorkOrderStatus.APPROVED, result.getStatus());
            assertEquals(1, result.getVersion());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(APPROVER.id(), WorkOrderStatus.SUBMITTED, WorkOrderStatus.APPROVED, "情况属实");
        }

        @Test
        @DisplayName("驳回：SUBMITTED -> REJECTED")
        void reject() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            WorkOrder result = service.reject(ORDER_ID, APPROVER, "描述不清");

            assertEquals(WorkOrderStatus.REJECTED, result.getStatus());
            assertEquals("描述不清", result.getRejectReason());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(APPROVER.id(), WorkOrderStatus.SUBMITTED, WorkOrderStatus.REJECTED, "描述不清");
        }

        @Test
        @DisplayName("指派：APPROVED -> ASSIGNED")
        void assign() {
            givenOrder(WorkOrderStatus.APPROVED);

            WorkOrder result = service.assign(ORDER_ID, HANDLER.id(), APPROVER);

            assertEquals(WorkOrderStatus.ASSIGNED, result.getStatus());
            assertEquals(HANDLER.id(), result.getHandlerId());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(APPROVER.id(), WorkOrderStatus.APPROVED, WorkOrderStatus.ASSIGNED,
                    "指派给处理人 " + HANDLER.id());
        }

        @Test
        @DisplayName("申请人本人可取消待审核工单，审核员可取消已指派工单")
        void cancelByApplicantAndApprover() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            WorkOrder cancelled = service.cancel(ORDER_ID, APPLICANT, "已自行恢复");
            assertEquals(WorkOrderStatus.CANCELLED, cancelled.getStatus());
            assertEquals("已自行恢复", cancelled.getRejectReason());

            givenOrder(WorkOrderStatus.ASSIGNED);
            WorkOrder cancelledByApprover = service.cancel(ORDER_ID, APPROVER, "设备报废");
            assertEquals(WorkOrderStatus.CANCELLED, cancelledByApprover.getStatus());
        }

        @Test
        @DisplayName("全流程：SUBMITTED -> APPROVED -> ASSIGNED -> IN_PROGRESS -> DONE")
        void fullFlow() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            service.approve(ORDER_ID, APPROVER, "情况属实");
            service.assign(ORDER_ID, HANDLER.id(), APPROVER);
            service.start(ORDER_ID, HANDLER);
            WorkOrder result = service.finish(ORDER_ID, HANDLER, "已修好");

            assertEquals(WorkOrderStatus.DONE, result.getStatus());
            assertEquals(4, result.getVersion());
            assertNotNull(result.getCompleteTime());
            verify(workOrderMapper, times(4)).update(isNull(), any(LambdaUpdateWrapper.class));
            verify(logMapper, times(4)).insert(any(WorkOrderLog.class));
        }
    }

    @Nested
    @DisplayName("非法流转与并发冲突")
    class IllegalTransitions {

        @Test
        @DisplayName("跳步、终态重开被拦，不写库不写日志")
        void illegalTransitionsBlocked() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            assertThrows(BusinessException.class, () -> service.assign(ORDER_ID, HANDLER.id(), APPROVER));
            assertThrows(BusinessException.class, () -> service.finish(ORDER_ID, HANDLER, "修好"));

            givenOrder(WorkOrderStatus.DONE);
            assertThrows(BusinessException.class, () -> service.approve(ORDER_ID, APPROVER, "重开"));

            givenOrder(WorkOrderStatus.CANCELLED);
            assertThrows(BusinessException.class, () -> service.approve(ORDER_ID, APPROVER, "再审"));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("CAS/乐观锁更新 0 行抛 409 冲突且不写日志")
        void casConflictThrows409() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            when(workOrderMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(0);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.approve(ORDER_ID, APPROVER, "情况属实"));

            assertEquals(409, e.getCode());
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }
    }

    @Nested
    @DisplayName("权限与水平隔离")
    class Permissions {

        @Test
        @DisplayName("申请人不能审核、处理人不能替他人开始/完成、审核员不能创建")
        void roleAndOwnershipEnforced() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            assertEquals(403, assertThrows(BusinessException.class,
                    () -> service.approve(ORDER_ID, APPLICANT, "自审")).getCode());

            givenOrder(WorkOrderStatus.ASSIGNED);
            assertEquals(403, assertThrows(BusinessException.class,
                    () -> service.start(ORDER_ID, OTHER_HANDLER)).getCode());

            givenOrder(WorkOrderStatus.IN_PROGRESS);
            assertEquals(403, assertThrows(BusinessException.class,
                    () -> service.finish(ORDER_ID, OTHER_HANDLER, "代完成")).getCode());

            assertEquals(403, assertThrows(BusinessException.class,
                    () -> service.create(new CreateWorkOrderRequest("标题", "描述", null, null, null), APPROVER))
                    .getCode());

            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("申请人不能查看或取消他人提交的工单")
        void applicantHorizontalIsolation() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            assertEquals(403, assertThrows(BusinessException.class,
                    () -> service.getDetail(ORDER_ID, OTHER_APPLICANT)).getCode());
            assertEquals(403, assertThrows(BusinessException.class,
                    () -> service.cancel(ORDER_ID, OTHER_APPLICANT, "乱取消")).getCode());
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("申请人分页查询强制覆写 applicantId 为本人")
        void pageListIsolatesApplicant() {
            doReturn(new Page<WorkOrder>(1, 10)).when(workOrderMapper).selectPage(any(Page.class), any());

            service.pageList(1, 10, null, null, 999L, APPLICANT);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<LambdaQueryWrapper<WorkOrder>> captor =
                    ArgumentCaptor.forClass(LambdaQueryWrapper.class);
            verify(workOrderMapper).selectPage(any(Page.class), captor.capture());
            String sqlSegment = captor.getValue().getSqlSegment();
            assertTrue(sqlSegment.contains("applicant_id"), sqlSegment);
            assertTrue(captor.getValue().getParamNameValuePairs().containsValue(APPLICANT.id()));
            assertFalse(captor.getValue().getParamNameValuePairs().containsValue(999L));
        }

        @Test
        @DisplayName("指派给非 HANDLER 角色抛 400")
        void assignToNonHandlerRejected() {
            givenOrder(WorkOrderStatus.APPROVED);
            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.assign(ORDER_ID, APPLICANT.id(), APPROVER));
            assertEquals(400, e.getCode());
            assertNoWriteNoLog();
        }
    }

    @Nested
    @DisplayName("查询、统计、删除与缓存 key")
    class QuerySummaryAndCacheKey {

        @Test
        @DisplayName("分页查询：关键字 OR 条件被括号包裹")
        void pageListKeywordOrIsParenthesized() {
            Page<WorkOrder> fakePage = new Page<>(1, 10);
            fakePage.setTotal(1);
            fakePage.setRecords(List.of(givenOrder(WorkOrderStatus.SUBMITTED)));
            doReturn(fakePage).when(workOrderMapper).selectPage(any(Page.class), any());

            PageResult<WorkOrder> result = service.pageList(
                    1, 10, " 电脑 ", WorkOrderStatus.SUBMITTED, APPLICANT.id(), APPROVER);

            assertEquals(1, result.total());
            @SuppressWarnings("unchecked")
            ArgumentCaptor<LambdaQueryWrapper<WorkOrder>> captor =
                    ArgumentCaptor.forClass(LambdaQueryWrapper.class);
            verify(workOrderMapper).selectPage(any(Page.class), captor.capture());
            String sqlSegment = captor.getValue().getSqlSegment();
            assertTrue(sqlSegment.contains("OR") && sqlSegment.contains(") AND"), sqlSegment);
        }

        @Test
        @DisplayName("summary 正确统计各状态数量和 SLA 升级数量")
        void summaryCountsStatusesAndEscalations() {
            WorkOrder o1 = givenOrder(WorkOrderStatus.SUBMITTED);
            o1.setSlaEscalated(true);
            WorkOrder o2 = givenOrder(WorkOrderStatus.DONE);
            o2.setSlaEscalated(false);
            when(workOrderMapper.selectList(any())).thenReturn(List.of(o1, o2));

            WorkOrderSummaryVO vo = service.summary(APPROVER);

            assertEquals(2, vo.total());
            assertEquals(1, vo.submitted());
            assertEquals(1, vo.done());
            assertEquals(1, vo.slaEscalated());
        }

        @Test
        @DisplayName("buildPageCacheKey 防碰撞")
        void buildPageCacheKeyNoCollision() {
            String nullKeyword = WorkOrderCacheService.buildPageCacheKey(1, 10, null, null, null);
            String blankKeyword = WorkOrderCacheService.buildPageCacheKey(1, 10, "   ", null, null);
            String literalNull = WorkOrderCacheService.buildPageCacheKey(1, 10, "null", null, null);
            assertEquals(nullKeyword, blankKeyword);
            assertNotEquals(nullKeyword, literalNull);
            assertNotEquals(
                    WorkOrderCacheService.buildPageCacheKey(1, 10, "a:SUBMITTED", null, null),
                    WorkOrderCacheService.buildPageCacheKey(1, 10, "a", WorkOrderStatus.SUBMITTED, null));
        }

        @Test
        @DisplayName("删除待审核/已取消工单成功，处理中工单拒绝删除")
        void deleteRules() {
            givenOrder(WorkOrderStatus.CANCELLED);
            when(workOrderMapper.deleteById(ORDER_ID)).thenReturn(1);
            assertTrue(service.deleteWorkOrder(ORDER_ID, APPLICANT));

            givenOrder(WorkOrderStatus.IN_PROGRESS);
            assertThrows(BusinessException.class, () -> service.deleteWorkOrder(ORDER_ID, APPROVER));
        }
    }
}
