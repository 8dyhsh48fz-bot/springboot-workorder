package com.example.workorder.integration;

import com.example.workorder.config.CacheConfig;
import com.example.workorder.dto.CreateWorkOrderRequest;
import com.example.workorder.entity.User;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.Role;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.mapper.UserMapper;
import com.example.workorder.mapper.WorkOrderLogMapper;
import com.example.workorder.mapper.WorkOrderMapper;
import com.example.workorder.security.AuthUser;
import com.example.workorder.service.WorkOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

/**
 * 真实事务回滚验证：当写流转日志失败时，工单状态与乐观锁版本号必须整事务回滚，
 * 且缓存切面不能在异常时错误失效或留下脏状态。
 */
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("真实 Spring 事务回滚与缓存一致性验证")
class WorkOrderTransactionRollbackTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private WorkOrderMapper workOrderMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private WorkOrderService workOrderService;
    @Autowired
    private CacheManager cacheManager;

    @SpyBean
    private WorkOrderLogMapper logMapper;

    private AuthUser applicant;
    private AuthUser approver;

    @BeforeEach
    void setUp() {
        reset(logMapper);
        jdbcTemplate.execute("TRUNCATE TABLE mq_consumed_event");
        jdbcTemplate.execute("TRUNCATE TABLE work_order_log");
        jdbcTemplate.execute("TRUNCATE TABLE work_order");
        jdbcTemplate.execute("TRUNCATE TABLE sys_user");
        cacheManager.getCache(CacheConfig.WORK_ORDER_DETAIL).clear();
        cacheManager.getCache(CacheConfig.WORK_ORDER_LIST).clear();

        User a = new User();
        a.setUsername("tx_applicant");
        a.setPassword(passwordEncoder.encode("123456"));
        a.setRealName("测试申请人");
        a.setRole(Role.APPLICANT);
        a.setCreateTime(LocalDateTime.now());
        userMapper.insert(a);
        applicant = new AuthUser(a.getId(), a.getUsername(), a.getRealName(), Role.APPLICANT);

        User ap = new User();
        ap.setUsername("tx_approver");
        ap.setPassword(passwordEncoder.encode("123456"));
        ap.setRealName("测试审核员");
        ap.setRole(Role.APPROVER);
        ap.setCreateTime(LocalDateTime.now());
        userMapper.insert(ap);
        approver = new AuthUser(ap.getId(), ap.getUsername(), ap.getRealName(), Role.APPROVER);
    }

    @Test
    @DisplayName("写日志抛异常时工单状态与版本号整事务回滚")
    void approveRollsBackWhenLogInsertFails() {
        WorkOrder created = workOrderService.create(
                new CreateWorkOrderRequest("事务回滚测试", "模拟写日志失败", "设备", "测试室", Priority.NORMAL),
                applicant);
        // 预热详情缓存
        assertEquals(WorkOrderStatus.SUBMITTED,
                workOrderService.getDetail(created.getId(), approver).getStatus());

        doThrow(new RuntimeException("simulated log insert failure"))
                .when(logMapper).insert(any(WorkOrderLog.class));

        assertThrows(RuntimeException.class,
                () -> workOrderService.approve(created.getId(), approver, "测试回滚"));

        WorkOrder persisted = workOrderMapper.selectById(created.getId());
        assertEquals(WorkOrderStatus.SUBMITTED, persisted.getStatus());
        assertEquals(0, persisted.getVersion());
        assertEquals(WorkOrderStatus.SUBMITTED,
                workOrderService.getDetail(created.getId(), approver).getStatus());
    }
}
