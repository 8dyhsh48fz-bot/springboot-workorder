package com.example.workorder.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.common.BusinessException;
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
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoSettings;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * WorkOrderService 状态机 + 权限 + CAS 单元测试（JUnit 5 + Mockito）。
 *
 * <p>不连真实数据库：三个 Mapper 都是 Mock，“查工单/查用户”返回手工造好的对象，
 * “写库”只记录调用。断言不只看返回对象，还验证写库次数与流转日志全字段，
 * 非法操作必须断言 update 与日志 insert 均为 never()，避免假测试。
 * 跑法：mvn test
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("WorkOrderService 状态机与权限")
class WorkOrderServiceImplTest {

    private static final Long APPLICANT_ID = 1L;
    private static final Long APPROVER_ID = 2L;
    private static final Long HANDLER_ID = 3L;
    private static final Long OTHER_HANDLER_ID = 4L;
    private static final Long ORDER_ID = 1L;

    @Mock
    private WorkOrderMapper workOrderMapper;
    @Mock
    private WorkOrderLogMapper logMapper;
    @Mock
    private UserMapper userMapper;

    private WorkOrderServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        // LambdaQueryWrapper / LambdaUpdateWrapper 解析方法引用需要 TableInfo，
        // 无 Spring/MyBatis 环境时手动初始化
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkOrder.class);
        TableInfoHelper.initTableInfo(assistant, WorkOrderLog.class);
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        service = new WorkOrderServiceImpl(workOrderMapper, logMapper, userMapper);
        stubUser(APPLICANT_ID, Role.APPLICANT);
        stubUser(APPROVER_ID, Role.APPROVER);
        stubUser(HANDLER_ID, Role.HANDLER);
        stubUser(OTHER_HANDLER_ID, Role.HANDLER);
        // CAS 更新默认成功（更新 1 行），并发冲突用例里单独改成 0
        when(workOrderMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
    }

    private void stubUser(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        when(userMapper.selectById(id)).thenReturn(user);
    }

    /** 造一张指定状态的工单，并让 Mock 的 selectById 查它时返回这张。 */
    private WorkOrder givenOrder(WorkOrderStatus status) {
        WorkOrder order = new WorkOrder();
        order.setId(ORDER_ID);
        order.setTitle("信息楼302电脑无法开机");
        order.setDescription("按电源没反应");
        order.setStatus(status);
        order.setApplicantId(APPLICANT_ID);
        if (status == WorkOrderStatus.ASSIGNED
                || status == WorkOrderStatus.IN_PROGRESS
                || status == WorkOrderStatus.DONE) {
            order.setHandlerId(HANDLER_ID);
        }
        when(workOrderMapper.selectById(ORDER_ID)).thenReturn(order);
        return order;
    }

    /** 断言唯一一条流转日志的全字段。 */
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
        assertNotNull(log.getCreateTime());
    }

    private void assertNoWriteNoLog() {
        verify(workOrderMapper, never()).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(logMapper, never()).insert(any(WorkOrderLog.class));
    }

    @Nested
    @DisplayName("合法流转")
    class LegalTransitions {

        @Test
        @DisplayName("创建工单：初始状态 SUBMITTED，默认优先级 NORMAL，并写一条提交日志")
        void create() {
            when(workOrderMapper.insert(any(WorkOrder.class))).thenAnswer(invocation -> {
                WorkOrder toInsert = invocation.getArgument(0);
                toInsert.setId(99L);
                return 1;
            });

            WorkOrder order = new WorkOrder();
            order.setTitle("实验室空调不制冷");
            order.setDescription("开了一小时还是热风");

            WorkOrder created = service.create(order, APPLICANT_ID);

            assertEquals(99L, created.getId());
            assertEquals(WorkOrderStatus.SUBMITTED, created.getStatus());
            assertEquals(Priority.NORMAL, created.getPriority());
            assertEquals(APPLICANT_ID, created.getApplicantId());

            ArgumentCaptor<WorkOrderLog> logCaptor = ArgumentCaptor.forClass(WorkOrderLog.class);
            verify(logMapper, times(1)).insert(logCaptor.capture());
            assertEquals(99L, logCaptor.getValue().getWorkOrderId());
            assertEquals(APPLICANT_ID, logCaptor.getValue().getOperatorId());
            assertNull(logCaptor.getValue().getFromStatus());
            assertEquals(WorkOrderStatus.SUBMITTED, logCaptor.getValue().getToStatus());
            assertEquals("提交工单", logCaptor.getValue().getRemark());
        }

        @Test
        @DisplayName("创建时伪造的 id/handlerId/rejectReason/completeTime 被忽略")
        void createIgnoresForgedFields() {
            ArgumentCaptor<WorkOrder> captor = ArgumentCaptor.forClass(WorkOrder.class);
            when(workOrderMapper.insert(any(WorkOrder.class))).thenReturn(1);

            WorkOrder forged = new WorkOrder();
            forged.setId(12345L);
            forged.setTitle("标题");
            forged.setDescription("描述");
            forged.setHandlerId(HANDLER_ID);
            forged.setRejectReason("伪造驳回理由");
            forged.setStatus(WorkOrderStatus.DONE);

            service.create(forged, APPLICANT_ID);

            verify(workOrderMapper, times(1)).insert(captor.capture());
            WorkOrder saved = captor.getValue();
            assertNull(saved.getId());
            assertNull(saved.getHandlerId());
            assertNull(saved.getRejectReason());
            assertNull(saved.getCompleteTime());
            assertEquals(WorkOrderStatus.SUBMITTED, saved.getStatus());
        }

        @Test
        @DisplayName("审核通过：SUBMITTED -> APPROVED，CAS 更新恰好 1 次")
        void approve() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            WorkOrder result = service.approve(ORDER_ID, APPROVER_ID, "情况属实");

            assertEquals(WorkOrderStatus.APPROVED, result.getStatus());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(APPROVER_ID, WorkOrderStatus.SUBMITTED,
                    WorkOrderStatus.APPROVED, "情况属实");
        }

        @Test
        @DisplayName("驳回：SUBMITTED -> REJECTED，驳回理由随同一次 CAS 更新保存")
        void reject() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            WorkOrder result = service.reject(ORDER_ID, APPROVER_ID, "描述不清，请补充照片");

            assertEquals(WorkOrderStatus.REJECTED, result.getStatus());
            assertEquals("描述不清，请补充照片", result.getRejectReason());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(APPROVER_ID, WorkOrderStatus.SUBMITTED,
                    WorkOrderStatus.REJECTED, "描述不清，请补充照片");
        }

        @Test
        @DisplayName("指派：APPROVED -> ASSIGNED，处理人随同一次 CAS 更新保存")
        void assign() {
            givenOrder(WorkOrderStatus.APPROVED);

            WorkOrder result = service.assign(ORDER_ID, HANDLER_ID, APPROVER_ID);

            assertEquals(WorkOrderStatus.ASSIGNED, result.getStatus());
            assertEquals(HANDLER_ID, result.getHandlerId());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(APPROVER_ID, WorkOrderStatus.APPROVED,
                    WorkOrderStatus.ASSIGNED, "指派给处理人 " + HANDLER_ID);
        }

        @Test
        @DisplayName("开始处理：ASSIGNED -> IN_PROGRESS")
        void start() {
            givenOrder(WorkOrderStatus.ASSIGNED);

            WorkOrder result = service.start(ORDER_ID, HANDLER_ID);

            assertEquals(WorkOrderStatus.IN_PROGRESS, result.getStatus());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(HANDLER_ID, WorkOrderStatus.ASSIGNED,
                    WorkOrderStatus.IN_PROGRESS, "开始处理");
        }

        @Test
        @DisplayName("完成：IN_PROGRESS -> DONE，完成时间随同一次 CAS 更新保存")
        void finish() {
            givenOrder(WorkOrderStatus.IN_PROGRESS);

            WorkOrder result = service.finish(ORDER_ID, HANDLER_ID, "已更换电源");

            assertEquals(WorkOrderStatus.DONE, result.getStatus());
            assertNotNull(result.getCompleteTime());
            verify(workOrderMapper, times(1)).update(isNull(), any(LambdaUpdateWrapper.class));
            assertSingleLog(HANDLER_ID, WorkOrderStatus.IN_PROGRESS,
                    WorkOrderStatus.DONE, "已更换电源");
        }

        @Test
        @DisplayName("全流程：CAS 更新恰好 4 次，每条日志全字段正确")
        void fullFlow() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            service.approve(ORDER_ID, APPROVER_ID, "情况属实");
            service.assign(ORDER_ID, HANDLER_ID, APPROVER_ID);
            service.start(ORDER_ID, HANDLER_ID);
            WorkOrder result = service.finish(ORDER_ID, HANDLER_ID, "已修好");

            assertEquals(WorkOrderStatus.DONE, result.getStatus());
            assertEquals(HANDLER_ID, result.getHandlerId());
            verify(workOrderMapper, times(4)).update(isNull(), any(LambdaUpdateWrapper.class));

            ArgumentCaptor<WorkOrderLog> logCaptor = ArgumentCaptor.forClass(WorkOrderLog.class);
            verify(logMapper, times(4)).insert(logCaptor.capture());
            List<WorkOrderLog> logs = logCaptor.getAllValues();
            assertLog(logs.get(0), APPROVER_ID, WorkOrderStatus.SUBMITTED,
                    WorkOrderStatus.APPROVED, "情况属实");
            assertLog(logs.get(1), APPROVER_ID, WorkOrderStatus.APPROVED,
                    WorkOrderStatus.ASSIGNED, "指派给处理人 " + HANDLER_ID);
            assertLog(logs.get(2), HANDLER_ID, WorkOrderStatus.ASSIGNED,
                    WorkOrderStatus.IN_PROGRESS, "开始处理");
            assertLog(logs.get(3), HANDLER_ID, WorkOrderStatus.IN_PROGRESS,
                    WorkOrderStatus.DONE, "已修好");
        }

        private void assertLog(WorkOrderLog log, Long operatorId, WorkOrderStatus from,
                               WorkOrderStatus to, String remark) {
            assertEquals(ORDER_ID, log.getWorkOrderId());
            assertEquals(operatorId, log.getOperatorId());
            assertEquals(from, log.getFromStatus());
            assertEquals(to, log.getToStatus());
            assertEquals(remark, log.getRemark());
        }
    }

    @Nested
    @DisplayName("非法流转与并发冲突：抛 BusinessException，且不写库、不写日志")
    class IllegalTransitions {

        @Test
        @DisplayName("待审核直接指派（跳过审核）被拦")
        void assignBeforeApprove() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.assign(ORDER_ID, HANDLER_ID, APPROVER_ID));

            assertTrue(e.getMessage().contains("状态不允许流转"));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("待审核直接完成（跳过全部中间步骤）被拦")
        void finishBeforeStart() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            assertThrows(BusinessException.class,
                    () -> service.finish(ORDER_ID, HANDLER_ID, "修好了"));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("已审核还没指派就开始处理被拦")
        void startBeforeAssign() {
            givenOrder(WorkOrderStatus.APPROVED);

            assertThrows(BusinessException.class, () -> service.start(ORDER_ID, HANDLER_ID));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("已驳回是终态，不能再审核")
        void approveAfterReject() {
            givenOrder(WorkOrderStatus.REJECTED);

            assertThrows(BusinessException.class,
                    () -> service.approve(ORDER_ID, APPROVER_ID, "再审一次"));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("已完成是终态，不能再流转")
        void transitionAfterDone() {
            givenOrder(WorkOrderStatus.DONE);

            assertThrows(BusinessException.class, () -> service.start(ORDER_ID, HANDLER_ID));
            assertThrows(BusinessException.class,
                    () -> service.approve(ORDER_ID, APPROVER_ID, "重开"));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("工单不存在时流转抛 404")
        void orderNotFound() {
            when(workOrderMapper.selectById(404L)).thenReturn(null);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.approve(404L, APPROVER_ID, "审核"));

            assertEquals(404, e.getCode());
            assertTrue(e.getMessage().contains("工单不存在"));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("CAS 更新 0 行（状态已被并发改掉）抛冲突异常且不写日志")
        void casConflict() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            when(workOrderMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(0);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.approve(ORDER_ID, APPROVER_ID, "情况属实"));

            assertEquals("工单状态已变更，请刷新后重试", e.getMessage());
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }
    }

    @Nested
    @DisplayName("角色与归属权限")
    class Permissions {

        @Test
        @DisplayName("申请人尝试审核/指派被 403 拦截，不写库不写日志")
        void applicantCannotApproveOrAssign() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            BusinessException e1 = assertThrows(BusinessException.class,
                    () -> service.approve(ORDER_ID, APPLICANT_ID, "自己审自己"));
            assertEquals(403, e1.getCode());

            BusinessException e2 = assertThrows(BusinessException.class,
                    () -> service.assign(ORDER_ID, HANDLER_ID, APPLICANT_ID));
            assertEquals(403, e2.getCode());

            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("申请人尝试开始处理/完成被 403 拦截")
        void applicantCannotStartOrFinish() {
            givenOrder(WorkOrderStatus.ASSIGNED);
            BusinessException e1 = assertThrows(BusinessException.class,
                    () -> service.start(ORDER_ID, APPLICANT_ID));
            assertEquals(403, e1.getCode());

            givenOrder(WorkOrderStatus.IN_PROGRESS);
            BusinessException e2 = assertThrows(BusinessException.class,
                    () -> service.finish(ORDER_ID, APPLICANT_ID, "自己修好了"));
            assertEquals(403, e2.getCode());

            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("不存在的操作人被 403 拦截")
        void unknownOperatorRejected() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            when(userMapper.selectById(999L)).thenReturn(null);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.approve(ORDER_ID, 999L, "审核"));

            assertEquals(403, e.getCode());
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("指派给非 HANDLER 角色被拦")
        void assignToNonHandlerRejected() {
            givenOrder(WorkOrderStatus.APPROVED);

            assertThrows(BusinessException.class,
                    () -> service.assign(ORDER_ID, APPLICANT_ID, APPROVER_ID));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("处理人 B 不能开始处理指派给处理人 A 的工单")
        void otherHandlerCannotStart() {
            givenOrder(WorkOrderStatus.ASSIGNED);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.start(ORDER_ID, OTHER_HANDLER_ID));

            assertEquals(403, e.getCode());
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("处理人 B 不能完成指派给处理人 A 的工单")
        void otherHandlerCannotFinish() {
            givenOrder(WorkOrderStatus.IN_PROGRESS);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.finish(ORDER_ID, OTHER_HANDLER_ID, "我替他修好了"));

            assertEquals(403, e.getCode());
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("审核员不能提交工单（create 需要 APPLICANT）")
        void approverCannotCreate() {
            WorkOrder order = new WorkOrder();
            order.setTitle("标题");
            order.setDescription("描述");

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.create(order, APPROVER_ID));

            assertEquals(403, e.getCode());
            verify(workOrderMapper, never()).insert(any(WorkOrder.class));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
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

            assertThrows(BusinessException.class, () -> service.create(order, APPLICANT_ID));
            verify(workOrderMapper, never()).insert(any(WorkOrder.class));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("申请人为空不能创建")
        void createWithoutApplicant() {
            WorkOrder order = new WorkOrder();
            order.setTitle("标题");
            order.setDescription("描述");

            assertThrows(BusinessException.class, () -> service.create(order, null));
            verify(workOrderMapper, never()).insert(any(WorkOrder.class));
            verify(logMapper, never()).insert(any(WorkOrderLog.class));
        }

        @Test
        @DisplayName("驳回不写理由被拦")
        void rejectWithoutReason() {
            assertThrows(BusinessException.class,
                    () -> service.reject(ORDER_ID, APPROVER_ID, ""));
            assertNoWriteNoLog();
        }

        @Test
        @DisplayName("指派不指定处理人被拦")
        void assignWithoutHandler() {
            assertThrows(BusinessException.class,
                    () -> service.assign(ORDER_ID, null, APPROVER_ID));
            assertNoWriteNoLog();
        }
    }

    @Nested
    @DisplayName("查询、删除与缓存 key")
    class QueryDeleteAndCacheKey {

        @Test
        @DisplayName("查详情返回工单（缓存注解在无 Spring 容器时不生效，直查 Mapper）")
        void getDetail() {
            WorkOrder order = givenOrder(WorkOrderStatus.SUBMITTED);

            assertSame(order, service.getDetail(ORDER_ID));
        }

        @Test
        @DisplayName("分页查询：关键字 OR 条件被括号包裹，状态/申请人过滤不被绕过")
        void pageListKeywordOrIsParenthesized() {
            Page<WorkOrder> fakePage = new Page<>(1, 10);
            fakePage.setTotal(1);
            fakePage.setRecords(List.of(givenOrder(WorkOrderStatus.SUBMITTED)));
            doReturn(fakePage).when(workOrderMapper).selectPage(any(Page.class), any());

            PageResult<WorkOrder> result = service.pageList(
                    1, 10, " 电脑 ", WorkOrderStatus.SUBMITTED, APPLICANT_ID);

            assertEquals(1, result.total());
            assertEquals(1, result.records().size());

            @SuppressWarnings("unchecked")
            ArgumentCaptor<LambdaQueryWrapper<WorkOrder>> captor =
                    ArgumentCaptor.forClass(LambdaQueryWrapper.class);
            verify(workOrderMapper, times(1)).selectPage(any(Page.class), captor.capture());
            String sqlSegment = captor.getValue().getSqlSegment();
            // 关键断言：OR 组被括号包裹，后面再 AND 状态/申请人条件，
            // 而不是 title LIKE ? OR ... OR location LIKE ? AND status = ?
            assertTrue(sqlSegment.contains("OR"), sqlSegment);
            assertTrue(sqlSegment.contains(") AND"), sqlSegment);
            // keyword 已 trim 后作为参数传入
            assertTrue(captor.getValue().getParamNameValuePairs().containsValue("%电脑%"),
                    captor.getValue().getParamNameValuePairs().toString());
        }

        @Test
        @DisplayName("分页参数规范化：page<1 归 1，size>100 归 100")
        void pageListNormalizesPageAndSize() {
            doReturn(new Page<WorkOrder>(1, 100))
                    .when(workOrderMapper).selectPage(any(Page.class), any());

            service.pageList(0, 1000, null, null, null);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Page<WorkOrder>> captor = ArgumentCaptor.forClass(Page.class);
            verify(workOrderMapper, times(1)).selectPage(captor.capture(), any());
            assertEquals(1, captor.getValue().getCurrent());
            assertEquals(100, captor.getValue().getSize());
        }

        @Test
        @DisplayName("logs 按工单 id 查询并按顺序返回")
        void logs() {
            WorkOrderLog first = new WorkOrderLog();
            first.setId(1L);
            first.setWorkOrderId(ORDER_ID);
            first.setToStatus(WorkOrderStatus.SUBMITTED);
            WorkOrderLog second = new WorkOrderLog();
            second.setId(2L);
            second.setWorkOrderId(ORDER_ID);
            second.setFromStatus(WorkOrderStatus.SUBMITTED);
            second.setToStatus(WorkOrderStatus.APPROVED);
            when(logMapper.selectList(any())).thenReturn(List.of(first, second));

            List<WorkOrderLog> result = service.logs(ORDER_ID);

            assertEquals(2, result.size());
            assertEquals(WorkOrderStatus.SUBMITTED, result.get(0).getToStatus());
            assertEquals(WorkOrderStatus.APPROVED, result.get(1).getToStatus());
            verify(logMapper, times(1)).selectList(any());
        }

        @Test
        @DisplayName("申请人本人可删除待审核工单（逻辑删除）")
        void deleteByOwner() {
            givenOrder(WorkOrderStatus.SUBMITTED);
            when(workOrderMapper.deleteById(ORDER_ID)).thenReturn(1);

            assertTrue(service.deleteWorkOrder(ORDER_ID, APPLICANT_ID));
            verify(workOrderMapper, times(1)).deleteById(ORDER_ID);
        }

        @Test
        @DisplayName("审核员可删除已驳回工单")
        void deleteByApprover() {
            givenOrder(WorkOrderStatus.REJECTED);
            when(workOrderMapper.deleteById(ORDER_ID)).thenReturn(1);

            assertTrue(service.deleteWorkOrder(ORDER_ID, APPROVER_ID));
            verify(workOrderMapper, times(1)).deleteById(ORDER_ID);
        }

        @Test
        @DisplayName("处理中/已完成工单不允许删除")
        void deleteInProgressOrDoneRejected() {
            givenOrder(WorkOrderStatus.IN_PROGRESS);
            assertThrows(BusinessException.class,
                    () -> service.deleteWorkOrder(ORDER_ID, APPLICANT_ID));

            givenOrder(WorkOrderStatus.DONE);
            assertThrows(BusinessException.class,
                    () -> service.deleteWorkOrder(ORDER_ID, APPROVER_ID));

            verify(workOrderMapper, never()).deleteById(any(Long.class));
        }

        @Test
        @DisplayName("非申请人本人且非审核员不能删除")
        void deleteByStrangerRejected() {
            givenOrder(WorkOrderStatus.SUBMITTED);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.deleteWorkOrder(ORDER_ID, HANDLER_ID));

            assertEquals(403, e.getCode());
            verify(workOrderMapper, never()).deleteById(any(Long.class));
        }

        @Test
        @DisplayName("删除不存在的工单抛 404")
        void deleteNotFound() {
            when(workOrderMapper.selectById(404L)).thenReturn(null);

            BusinessException e = assertThrows(BusinessException.class,
                    () -> service.deleteWorkOrder(404L, APPLICANT_ID));

            assertEquals(404, e.getCode());
            verify(workOrderMapper, never()).deleteById(any(Long.class));
        }

        @Test
        @DisplayName("buildPageCacheKey 防碰撞：null/空白/\"null\"字面量/含冒号关键字互不相同")
        void buildPageCacheKeyNoCollision() {
            String nullKeyword = WorkOrderServiceImpl.buildPageCacheKey(1, 10, null, null, null);
            String blankKeyword = WorkOrderServiceImpl.buildPageCacheKey(1, 10, "   ", null, null);
            String literalNull = WorkOrderServiceImpl.buildPageCacheKey(1, 10, "null", null, null);
            // null 与空白都规范化为空段，key 相同是预期行为（同一查询条件）
            assertEquals(nullKeyword, blankKeyword);
            // 但字面量 "null" 是真实关键字，不能与“没传关键字”撞 key
            assertNotEquals(nullKeyword, literalNull);

            String colonInKeyword = WorkOrderServiceImpl.buildPageCacheKey(
                    1, 10, "a:SUBMITTED", null, null);
            String keywordPlusStatus = WorkOrderServiceImpl.buildPageCacheKey(
                    1, 10, "a", WorkOrderStatus.SUBMITTED, null);
            assertNotEquals(colonInKeyword, keywordPlusStatus);

            // 规范化一致：page=0 与 page=1、size=1000 与 size=100 是同一查询，key 相同
            assertEquals(
                    WorkOrderServiceImpl.buildPageCacheKey(1, 100, "电脑", null, null),
                    WorkOrderServiceImpl.buildPageCacheKey(0, 1000, " 电脑 ", null, null));
        }
    }
}
