package com.example.workorder.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.entity.User;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.enums.Role;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.UserMapper;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 缓存行为真实验证：最小 Spring 配置（@EnableCaching + ConcurrentMapCacheManager
 * + WorkOrderServiceImpl + Mock Mapper），不启动整个应用、不连数据库/Redis。
 * 验证注解真的生效：命中不打库、空结果不缓存、写操作后缓存失效。
 */
@SpringJUnitConfig(WorkOrderCacheBehaviorTest.TestConfig.class)
@DisplayName("WorkOrderService 缓存行为")
class WorkOrderCacheBehaviorTest {

    private static final WorkOrderMapper WORK_ORDER_MAPPER = Mockito.mock(WorkOrderMapper.class);
    private static final WorkOrderLogMapper LOG_MAPPER = Mockito.mock(WorkOrderLogMapper.class);
    private static final UserMapper USER_MAPPER = Mockito.mock(UserMapper.class);

    @Configuration
    @EnableCaching
    static class TestConfig {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager(
                    CacheConfig.WORK_ORDER_DETAIL, CacheConfig.WORK_ORDER_LIST);
        }

        @Bean
        WorkOrderServiceImpl workOrderService() {
            return new WorkOrderServiceImpl(WORK_ORDER_MAPPER, LOG_MAPPER, USER_MAPPER);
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
        stubUser(1L, Role.APPLICANT);
        stubUser(2L, Role.APPROVER);
        when(WORK_ORDER_MAPPER.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
    }

    private void stubUser(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        when(USER_MAPPER.selectById(id)).thenReturn(user);
    }

    private WorkOrder stubOrder(WorkOrderStatus status) {
        WorkOrder order = new WorkOrder();
        order.setId(1L);
        order.setTitle("信息楼302电脑无法开机");
        order.setStatus(status);
        order.setApplicantId(1L);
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
    @DisplayName("同一 id 连续两次 getDetail 只查 1 次库")
    void getDetailHitsCache() {
        stubOrder(WorkOrderStatus.SUBMITTED);

        WorkOrder first = service.getDetail(1L);
        WorkOrder second = service.getDetail(1L);

        assertEquals(1L, first.getId());
        assertEquals(1L, second.getId());
        verify(WORK_ORDER_MAPPER, times(1)).selectById(1L);
    }

    @Test
    @DisplayName("getDetail 返回 null 不缓存，之后工单存在能正常查到")
    void getDetailNullNotCached() {
        when(WORK_ORDER_MAPPER.selectById(9L)).thenReturn(null);

        assertNull(service.getDetail(9L));
        assertNull(service.getDetail(9L));
        verify(WORK_ORDER_MAPPER, times(2)).selectById(9L);

        WorkOrder created = new WorkOrder();
        created.setId(9L);
        created.setStatus(WorkOrderStatus.SUBMITTED);
        when(WORK_ORDER_MAPPER.selectById(9L)).thenReturn(created);

        assertEquals(9L, service.getDetail(9L).getId());
    }

    @Test
    @DisplayName("approve 后详情与列表缓存都被失效")
    void approveEvictsDetailAndList() {
        stubOrder(WorkOrderStatus.SUBMITTED);
        stubPage();

        service.getDetail(1L);
        service.pageList(1, 10, null, null, null);
        service.pageList(1, 10, null, null, null);
        verify(WORK_ORDER_MAPPER, times(1)).selectPage(any(Page.class), any());

        service.approve(1L, 2L, "情况属实");
        clearInvocations(WORK_ORDER_MAPPER);

        service.getDetail(1L);
        service.pageList(1, 10, null, null, null);
        verify(WORK_ORDER_MAPPER, times(1)).selectById(1L);
        verify(WORK_ORDER_MAPPER, times(1)).selectPage(any(Page.class), any());
    }

    @Test
    @DisplayName("deleteWorkOrder 后详情与列表缓存都被失效")
    void deleteEvictsDetailAndList() {
        stubOrder(WorkOrderStatus.SUBMITTED);
        stubPage();
        when(WORK_ORDER_MAPPER.deleteById(1L)).thenReturn(1);

        service.getDetail(1L);
        service.pageList(1, 10, null, null, null);

        service.deleteWorkOrder(1L, 1L);
        clearInvocations(WORK_ORDER_MAPPER);

        service.getDetail(1L);
        service.pageList(1, 10, null, null, null);
        verify(WORK_ORDER_MAPPER, times(1)).selectById(1L);
        verify(WORK_ORDER_MAPPER, times(1)).selectPage(any(Page.class), any());
    }
}
