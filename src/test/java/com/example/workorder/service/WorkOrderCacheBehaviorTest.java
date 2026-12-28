package com.example.workorder.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.common.BusinessException;
import com.example.workorder.config.AppProperties;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.entity.User;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.enums.Role;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.UserMapper;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import com.example.workorder.security.AuthUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 缓存行为真实验证：命中不打库、空结果不缓存、写后缓存失效，
 * 以及缓存命中后依然执行申请人水平越权校验。
 */
@SpringJUnitConfig(WorkOrderCacheBehaviorTest.TestConfig.class)
@DisplayName("WorkOrderService 缓存行为与权限隔离")
class WorkOrderCacheBehaviorTest {

    private static final WorkOrderMapper WORK_ORDER_MAPPER = Mockito.mock(WorkOrderMapper.class);
    private static final WorkOrderLogMapper LOG_MAPPER = Mockito.mock(WorkOrderLogMapper.class);
    private static final UserMapper USER_MAPPER = Mockito.mock(UserMapper.class);

    private static final AuthUser APPLICANT = new AuthUser(1L, "applicant", "报修用户A", Role.APPLICANT);
    private static final AuthUser OTHER_APPLICANT = new AuthUser(9L, "applicant2", "报修用户E", Role.APPLICANT);
    private static final AuthUser APPROVER = new AuthUser(2L, "approver", "审核专员B", Role.APPROVER);

    @Configuration
    @EnableCaching(order = Ordered.HIGHEST_PRECEDENCE)
    static class TestConfig {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(
                    CacheConfig.WORK_ORDER_DETAIL, CacheConfig.WORK_ORDER_LIST);
        }

        @Bean
        WorkOrderCacheService workOrderCacheService() {
            return new WorkOrderCacheService(WORK_ORDER_MAPPER);
        }

        @Bean
        WorkOrderServiceImpl workOrderService(WorkOrderCacheService cacheService,
                                              ApplicationEventPublisher publisher) {
            return new WorkOrderServiceImpl(
                    WORK_ORDER_MAPPER, LOG_MAPPER, USER_MAPPER,
                    cacheService, publisher, new AppProperties());
        }
    }

    @Autowired
    private WorkOrderService service;

    @Autowired
    private CacheManager cacheManager;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkOrder.class);
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        Mockito.reset(WORK_ORDER_MAPPER, LOG_MAPPER, USER_MAPPER);
        cacheManager.getCache(CacheConfig.WORK_ORDER_DETAIL).clear();
        cacheManager.getCache(CacheConfig.WORK_ORDER_LIST).clear();
        when(WORK_ORDER_MAPPER.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
    }

    private WorkOrder stubOrder(WorkOrderStatus status) {
        WorkOrder order = new WorkOrder();
        order.setId(1L);
        order.setTitle("信息楼302设备无法开机");
        order.setStatus(status);
        order.setApplicantId(APPLICANT.id());
        order.setVersion(0);
        when(WORK_ORDER_MAPPER.selectById(1L)).thenReturn(order);
        return order;
    }

    private void stubPage() {
        Page<WorkOrder> page = new Page<>(1, 10);
        page.setTotal(1);
        page.setRecords(List.of(new WorkOrder()));
        doReturn(page).when(WORK_ORDER_MAPPER).selectPage(any(Page.class), any());
    }

    @Test
    @DisplayName("同一 id 连续两次 getDetail 只查 1 次库，且其他申请人命中缓存仍被 403 拦截")
    void getDetailHitsCacheAndStillChecksOwnership() {
        stubOrder(WorkOrderStatus.SUBMITTED);

        assertEquals(1L, service.getDetail(1L, APPROVER).getId());
        assertEquals(1L, service.getDetail(1L, APPLICANT).getId());
        verify(WORK_ORDER_MAPPER, times(1)).selectById(1L);

        // 即使 APPROVER 已经把工单放进缓存，无关申请人仍然不能读
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.getDetail(1L, OTHER_APPLICANT));
        assertEquals(403, e.getCode());
    }

    @Test
    @DisplayName("getDetail 不存在返回 404 且不缓存空结果")
    void getDetailNullNotCached() {
        when(WORK_ORDER_MAPPER.selectById(9L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.getDetail(9L, APPROVER));
        assertThrows(BusinessException.class, () -> service.getDetail(9L, APPROVER));
        verify(WORK_ORDER_MAPPER, times(2)).selectById(9L);

        WorkOrder created = new WorkOrder();
        created.setId(9L);
        created.setStatus(WorkOrderStatus.SUBMITTED);
        when(WORK_ORDER_MAPPER.selectById(9L)).thenReturn(created);
        assertEquals(9L, service.getDetail(9L, APPROVER).getId());
    }

    @Test
    @DisplayName("approve 与 deleteWorkOrder 后详情和列表缓存均失效")
    void writeEvictsDetailAndList() {
        stubOrder(WorkOrderStatus.SUBMITTED);
        stubPage();

        service.getDetail(1L, APPROVER);
        service.pageList(1, 10, null, null, null, APPROVER);
        service.pageList(1, 10, null, null, null, APPROVER);
        verify(WORK_ORDER_MAPPER, times(1)).selectPage(any(Page.class), any());

        service.approve(1L, APPROVER, "情况属实");
        clearInvocations(WORK_ORDER_MAPPER);

        service.getDetail(1L, APPROVER);
        service.pageList(1, 10, null, null, null, APPROVER);
        verify(WORK_ORDER_MAPPER, times(1)).selectById(1L);
        verify(WORK_ORDER_MAPPER, times(1)).selectPage(any(Page.class), any());

        when(WORK_ORDER_MAPPER.deleteById(1L)).thenReturn(1);
        stubOrder(WorkOrderStatus.SUBMITTED);
        service.deleteWorkOrder(1L, APPLICANT);
        clearInvocations(WORK_ORDER_MAPPER);

        service.getDetail(1L, APPROVER);
        verify(WORK_ORDER_MAPPER, times(1)).selectById(1L);
    }
}
