package com.example.workorder.controller;

import com.example.workorder.common.BusinessException;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.service.WorkOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller 层测试：@WebMvcTest 只加载 Web 层，Service 用 @MockBean 替代。
 * 验证 DTO 校验、BusinessException 状态码映射、非法参数与兜底异常不泄露细节。
 */
@WebMvcTest(WorkOrderController.class)
@DisplayName("WorkOrderController 接口与异常映射")
class WorkOrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private WorkOrderService workOrderService;

    @Test
    @DisplayName("合法提交工单返回 200")
    void createValid() throws Exception {
        WorkOrder created = new WorkOrder();
        created.setId(1L);
        created.setStatus(WorkOrderStatus.SUBMITTED);
        when(workOrderService.create(any(WorkOrder.class), eq(1L))).thenReturn(created);

        mockMvc.perform(post("/work-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"applicantId":1,"title":"信息楼302电脑无法开机",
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
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"applicantId":1,"title":"","description":"按电源没反应"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("BusinessException 403 映射为 HTTP 403")
    void businessForbiddenReturns403() throws Exception {
        when(workOrderService.approve(eq(1L), eq(1L), any()))
                .thenThrow(new BusinessException(403, "无权限：该操作需要审核员角色"));

        mockMvc.perform(post("/work-orders/1/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"operatorId":1,"remark":"自己审自己"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("工单不存在返回 HTTP 404")
    void getOneNotFoundReturns404() throws Exception {
        when(workOrderService.getDetail(404L)).thenReturn(null);

        mockMvc.perform(get("/work-orders/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("工单不存在"));
    }

    @Test
    @DisplayName("非法枚举参数返回 HTTP 400")
    void illegalStatusParamReturns400() throws Exception {
        mockMvc.perform(get("/work-orders").param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("分页 size 超过 100 返回 HTTP 400")
    void pageSizeTooLargeReturns400() throws Exception {
        mockMvc.perform(get("/work-orders").param("size", "1000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("兜底 RuntimeException 返回 HTTP 500 且不泄露异常细节")
    void unexpectedExceptionReturns500WithoutDetail() throws Exception {
        when(workOrderService.getDetail(1L))
                .thenThrow(new RuntimeException("sensitive-internal-detail"));

        mockMvc.perform(get("/work-orders/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("系统繁忙，请稍后重试"))
                .andExpect(content().string(not(containsString("sensitive-internal-detail"))));
    }
}
