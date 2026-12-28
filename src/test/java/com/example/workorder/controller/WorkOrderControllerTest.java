package com.example.workorder.controller;

import com.example.workorder.common.BusinessException;
import com.example.workorder.config.SecurityConfig;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.enums.Role;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.security.AuthUser;
import com.example.workorder.security.JwtService;
import com.example.workorder.service.WorkOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc 切片测试：验证 Spring Security 401/403、@PreAuthorize RBAC、
 * DTO @Valid 校验、异常状态码映射及兜底 500 不泄露细节。
 */
@WebMvcTest(WorkOrderController.class)
@Import(SecurityConfig.class)
@DisplayName("WorkOrderController 安全鉴权与异常映射")
class WorkOrderControllerTest {

    private static final AuthUser APPLICANT = new AuthUser(1L, "applicant", "报修用户A", Role.APPLICANT);
    private static final AuthUser APPROVER = new AuthUser(2L, "approver", "审核专员B", Role.APPROVER);

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private WorkOrderService workOrderService;

    @MockBean
    private JwtService jwtService;

    private Authentication auth(AuthUser user) {
        return new UsernamePasswordAuthenticationToken(user, null, user.authorities());
    }

    @Test
    @DisplayName("未登录访问受保护接口返回 HTTP 401")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/work-orders/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    @DisplayName("APPLICANT 调用 /approve 被 @PreAuthorize 拦截返回 HTTP 403")
    void preAuthorizeForbiddenReturns403() throws Exception {
        mockMvc.perform(post("/work-orders/1/approve")
                        .with(authentication(auth(APPLICANT)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"remark\":\"自审\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("合法 APPLICANT 提交工单返回 200")
    void createValidReturns200() throws Exception {
        WorkOrder created = new WorkOrder();
        created.setId(1L);
        created.setStatus(WorkOrderStatus.SUBMITTED);
        when(workOrderService.create(any(), eq(APPLICANT))).thenReturn(created);

        mockMvc.perform(post("/work-orders")
                        .with(authentication(auth(APPLICANT)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"信息楼302设备无法开机",
                                 "description":"按电源没反应","category":"设备",
                                 "location":"信息楼302","priority":"HIGH"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
    }

    @Test
    @DisplayName("DTO 校验失败（标题为空）返回 HTTP 400")
    void createBlankTitleReturns400() throws Exception {
        mockMvc.perform(post("/work-orders")
                        .with(authentication(auth(APPLICANT)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"","description":"按电源没反应"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("工单不存在返回 HTTP 404")
    void getOneNotFoundReturns404() throws Exception {
        when(workOrderService.getDetail(404L, APPROVER))
                .thenThrow(new BusinessException(404, "工单不存在"));

        mockMvc.perform(get("/work-orders/404")
                        .with(authentication(auth(APPROVER))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("非法枚举参数与超限分页返回 HTTP 400")
    void illegalQueryParamsReturn400() throws Exception {
        mockMvc.perform(get("/work-orders")
                        .with(authentication(auth(APPROVER)))
                        .param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/work-orders")
                        .with(authentication(auth(APPROVER)))
                        .param("size", "1000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("兜底 RuntimeException 返回 HTTP 500 且不泄露内部细节")
    void unexpectedExceptionReturns500WithoutDetail() throws Exception {
        when(workOrderService.getDetail(1L, APPROVER))
                .thenThrow(new RuntimeException("sensitive-internal-detail"));

        mockMvc.perform(get("/work-orders/1")
                        .with(authentication(auth(APPROVER))))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("系统繁忙，请稍后重试"))
                .andExpect(content().string(not(containsString("sensitive-internal-detail"))));
    }
}
