package com.example.workorder.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.workorder.common.BusinessException;
import com.example.workorder.config.CacheConfig;
import com.example.workorder.dto.CreateWorkOrderRequest;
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
import com.example.workorder.security.AuthUser;
import com.example.workorder.service.SlaEscalationService;
import com.example.workorder.service.WorkOrderService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 真实全链路集成测试（Spring Boot + H2 MySQL 模式 + Spring Security JWT + Caffeine + 事务 + 多线程并发）：
 * 不 Mock Mapper，直接命中真实 SQL 与事务提交边界。
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DisplayName("全链路集成测试（真实 SQL、JWT、并发 CAS 与 SLA 幂等）")
class WorkOrderIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private WorkOrderMapper workOrderMapper;
    @Autowired
    private WorkOrderLogMapper logMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private WorkOrderService workOrderService;
    @Autowired
    private SlaEscalationService slaEscalationService;
    @Autowired
    private CacheManager cacheManager;

    private User applicant1;
    private User applicant2;
    private User approver;
    private User handler1;
    private User handler2;

    @BeforeEach
    void resetDatabase() {
        jdbcTemplate.execute("TRUNCATE TABLE mq_consumed_event");
        jdbcTemplate.execute("TRUNCATE TABLE work_order_log");
        jdbcTemplate.execute("TRUNCATE TABLE work_order");
        jdbcTemplate.execute("TRUNCATE TABLE sys_user");
        cacheManager.getCache(CacheConfig.WORK_ORDER_DETAIL).clear();
        cacheManager.getCache(CacheConfig.WORK_ORDER_LIST).clear();

        applicant1 = insertUser("applicant", "报修用户A", Role.APPLICANT);
        applicant2 = insertUser("applicant2", "报修用户E", Role.APPLICANT);
        approver = insertUser("approver", "审核专员B", Role.APPROVER);
        handler1 = insertUser("handler", "维修工程师C", Role.HANDLER);
        handler2 = insertUser("handler2", "维修工程师D", Role.HANDLER);
    }

    private User insertUser(String username, String realName, Role role) {
        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode("123456"));
        user.setRealName(realName);
        user.setRole(role);
        user.setPhone("13800000000");
        user.setCreateTime(LocalDateTime.now());
        userMapper.insert(user);
        return user;
    }

    private String loginAndGetToken(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"123456"}
                                """.formatted(username)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("token").asText();
    }

    @Test
    @DisplayName("端到端 JWT RBAC + 状态机全流程 + 水平越权隔离")
    void endToEndJwtWorkflowAndIsolation() throws Exception {
        // 1. 注册新申请人，再次注册同用户名返回 409
        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"freshman","password":"secret123","realName":"新用户"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("APPLICANT"));
        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"freshman","password":"secret123","realName":"新用户"}
                                """))
                .andExpect(status().isConflict());

        String applicantToken = loginAndGetToken("applicant");
        String otherApplicantToken = loginAndGetToken("applicant2");
        String approverToken = loginAndGetToken("approver");
        String handler1Token = loginAndGetToken("handler");
        String handler2Token = loginAndGetToken("handler2");

        // 2. 提交工单
        MvcResult createResult = mockMvc.perform(post("/work-orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + applicantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"实验楼302空调异常","description":"不制冷且异响",
                                 "category":"设备","location":"实验楼302","priority":"HIGH"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        long orderId = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // 3. 越权验证：其他申请人不能看详情；申请人不能审核
        mockMvc.perform(get("/work-orders/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherApplicantToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/work-orders/" + orderId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + applicantToken))
                .andExpect(status().isForbidden());

        // 4. 审核 -> 指派给 handler1 -> handler2 冒领拦截 -> handler1 开始 -> 完成
        mockMvc.perform(post("/work-orders/" + orderId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + approverToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        mockMvc.perform(post("/work-orders/" + orderId + "/assign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + approverToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handlerId\":" + handler1.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ASSIGNED"));

        mockMvc.perform(post("/work-orders/" + orderId + "/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + handler2Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/work-orders/" + orderId + "/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + handler1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        mockMvc.perform(post("/work-orders/" + orderId + "/finish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + handler1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"remark\":\"已更换压缩机继电器\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.version").value(4));

        // 5. 审计日志共 5 条，概览统计准确
        mockMvc.perform(get("/work-orders/" + orderId + "/logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + applicantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5));

        mockMvc.perform(get("/work-orders/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + approverToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.done").value(1));
    }

    @Test
    @DisplayName("真实 SQL 校验：keyword 的 OR 条件不能绕过 status 与 applicantId 过滤")
    void realSqlKeywordDoesNotBypassFilters() {
        AuthUser a1 = new AuthUser(applicant1.getId(), applicant1.getUsername(), applicant1.getRealName(), Role.APPLICANT);
        AuthUser a2 = new AuthUser(applicant2.getId(), applicant2.getUsername(), applicant2.getRealName(), Role.APPLICANT);
        AuthUser ap = new AuthUser(approver.getId(), approver.getUsername(), approver.getRealName(), Role.APPROVER);

        WorkOrder o1 = workOrderService.create(
                new CreateWorkOrderRequest("信息楼空调漏水", "制冷正常但滴水", "设备", "信息楼101", Priority.NORMAL), a1);
        WorkOrder o2 = workOrderService.create(
                new CreateWorkOrderRequest("实验楼空调异响", "需要检查风机", "设备", "实验楼202", Priority.HIGH), a2);
        workOrderService.approve(o2.getId(), ap, "审核通过");

        // 关键词“空调”同时匹配 o1(title) 和 o2(title)，但 status=SUBMITTED 必须精准过滤掉已 APPROVED 的 o2
        PageResult<WorkOrder> filtered = workOrderService.pageList(
                1, 10, "空调", WorkOrderStatus.SUBMITTED, null, ap);
        assertEquals(1, filtered.total());
        assertEquals(o1.getId(), filtered.records().get(0).getId());
    }

    @Test
    @DisplayName("10 线程并发审批同一工单：严格仅 1 次成功、9 次 409 冲突、日志仅 1 条 APPROVED")
    void concurrentApproveCasAllowsExactlyOneWinner() throws Exception {
        AuthUser a1 = new AuthUser(applicant1.getId(), applicant1.getUsername(), applicant1.getRealName(), Role.APPLICANT);
        AuthUser ap = new AuthUser(approver.getId(), approver.getUsername(), approver.getRealName(), Role.APPROVER);
        WorkOrder created = workOrderService.create(
                new CreateWorkOrderRequest("并发抢单测试", "验证 CAS 原子防重", "设备", "机房A", Priority.HIGH), a1);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger conflictCount = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                ready.countDown();
                startGate.await();
                try {
                    workOrderService.approve(created.getId(), ap, "并发审核");
                    successCount.incrementAndGet();
                } catch (BusinessException e) {
                    if (e.getCode() == 409) {
                        conflictCount.incrementAndGet();
                    } else {
                        throw e;
                    }
                }
                return null;
            });
        }

        List<Future<Void>> futures = new ArrayList<>();
        for (Callable<Void> task : tasks) {
            futures.add(pool.submit(task));
        }
        ready.await();
        startGate.countDown();
        for (Future<Void> future : futures) {
            future.get();
        }
        pool.shutdown();

        assertEquals(1, successCount.get());
        assertEquals(9, conflictCount.get());

        WorkOrder persisted = workOrderMapper.selectById(created.getId());
        assertEquals(WorkOrderStatus.APPROVED, persisted.getStatus());
        assertEquals(1, persisted.getVersion());

        List<WorkOrderLog> logs = logMapper.selectList(
                new LambdaQueryWrapper<WorkOrderLog>().eq(WorkOrderLog::getWorkOrderId, created.getId()));
        assertEquals(2, logs.size()); // 1 条提交 + 1 条审核
    }

    @Test
    @DisplayName("真实数据库验证 SLA 超时升级与 MQ 消费幂等去重")
    void slaEscalationAndIdempotencyAgainstRealDatabase() {
        AuthUser a1 = new AuthUser(applicant1.getId(), applicant1.getUsername(), applicant1.getRealName(), Role.APPLICANT);
        AuthUser ap = new AuthUser(approver.getId(), approver.getUsername(), approver.getRealName(), Role.APPROVER);
        AuthUser h1 = new AuthUser(handler1.getId(), handler1.getUsername(), handler1.getRealName(), Role.HANDLER);

        WorkOrder created = workOrderService.create(
                new CreateWorkOrderRequest("网络交换机告警", "二楼接入层丢包", "网络", "二楼弱电间", Priority.NORMAL), a1);
        // 先读进缓存，验证 SLA 升级后缓存会被同步失效
        assertEquals(Priority.NORMAL, workOrderService.getDetail(created.getId(), ap).getPriority());

        // 1. 首次超时消费：成功升级为 URGENT 并写入审计日志
        assertTrue(slaEscalationService.handleTimeout("sla-evt-1", created.getId()));
        WorkOrder afterEscalation = workOrderService.getDetail(created.getId(), ap);
        assertEquals(Priority.URGENT, afterEscalation.getPriority());
        assertTrue(afterEscalation.getSlaEscalated());
        assertNotNull(afterEscalation.getEscalatedAt());

        // 2. 相同 eventId 重复投递 & 新 eventId 重复触发：均幂等跳过
        assertFalse(slaEscalationService.handleTimeout("sla-evt-1", created.getId()));
        assertFalse(slaEscalationService.handleTimeout("sla-evt-2", created.getId()));

        // 3. 已进入 IN_PROGRESS 的工单即使触发超时也不升级
        WorkOrder order2 = workOrderService.create(
                new CreateWorkOrderRequest("门禁读卡器故障", "刷卡无反应", "设备", "东门", Priority.NORMAL), a1);
        workOrderService.approve(order2.getId(), ap, "通过");
        workOrderService.assign(order2.getId(), h1.id(), ap);
        workOrderService.start(order2.getId(), h1);
        assertFalse(slaEscalationService.handleTimeout("sla-evt-3", order2.getId()));
        assertEquals(Priority.NORMAL, workOrderMapper.selectById(order2.getId()).getPriority());
    }
}
