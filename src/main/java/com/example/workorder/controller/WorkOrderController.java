package com.example.workorder.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workorder.common.Result;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.service.WorkOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 只负责接请求、调 Service、包 Result，不写业务规则。
 * 业务规则（状态能不能转、驳回要不要理由）都在 Service 里。
 *
 * 学习阶段先用请求体里的 operatorId / applicantId 代表“当前是谁在操作”，
 * 后面接了登录 + JWT 后再改成从 token 里取，就不用每个接口都传 id 了。
 *
 * @Tag / @Operation 是 Swagger 文档注解，启动后在 /swagger-ui.html 能看到并直接试调。
 */
@Tag(name = "工单管理", description = "报修工单的提交、审核、指派、处理、完成与查询")
@RestController
@RequestMapping("/work-orders")
public class WorkOrderController {

    private final WorkOrderService workOrderService;

    public WorkOrderController(WorkOrderService workOrderService) {
        this.workOrderService = workOrderService;
    }

    // 提交：POST /work-orders?applicantId=1
    // Body: {"title":"信息楼302电脑无法开机","description":"按电源没反应","category":"设备","location":"信息楼302","priority":"HIGH"}
    @Operation(summary = "提交工单", description = "新建工单，初始状态 SUBMITTED（待审核）")
    @PostMapping
    public Result<WorkOrder> create(@RequestBody WorkOrder order,
                                    @Parameter(description = "申请人 id") @RequestParam Long applicantId) {
        return Result.ok(workOrderService.create(order, applicantId));
    }

    // 查一个：GET /work-orders/1
    @Operation(summary = "查工单详情", description = "走缓存：同一 id 重复查询直接返回缓存，工单流转/删除后缓存失效")
    @GetMapping("/{id}")
    public Result<WorkOrder> getOne(@Parameter(description = "工单 id") @PathVariable Long id) {
        WorkOrder order = workOrderService.getDetail(id);
        if (order == null) {
            return Result.fail("工单不存在");
        }
        return Result.ok(order);
    }

    // 分页查：GET /work-orders?page=1&size=10&keyword=电脑&status=SUBMITTED&applicantId=1
    // status 传枚举名：SUBMITTED / APPROVED / REJECTED / ASSIGNED / IN_PROGRESS / DONE
    @Operation(summary = "分页查工单列表", description = "可按关键字、状态、申请人筛选；相同条件的查询走缓存")
    @GetMapping
    public Result<Page<WorkOrder>> list(
            @Parameter(description = "页码，从 1 开始") @RequestParam(defaultValue = "1") long page,
            @Parameter(description = "每页条数") @RequestParam(defaultValue = "10") long size,
            @Parameter(description = "关键字，匹配标题/描述/地点") @RequestParam(required = false) String keyword,
            @Parameter(description = "状态枚举名，如 SUBMITTED") @RequestParam(required = false) WorkOrderStatus status,
            @Parameter(description = "申请人 id") @RequestParam(required = false) Long applicantId) {
        return Result.ok(workOrderService.pageList(page, size, keyword, status, applicantId));
    }

    // 审核通过：POST /work-orders/1/approve  Body: {"operatorId":2,"remark":"情况属实"}
    @Operation(summary = "审核通过", description = "SUBMITTED → APPROVED")
    @PostMapping("/{id}/approve")
    public Result<WorkOrder> approve(@Parameter(description = "工单 id") @PathVariable Long id,
                                     @RequestBody Map<String, Object> body) {
        Long operatorId = toLong(body.get("operatorId"));
        String remark = (String) body.getOrDefault("remark", "审核通过");
        return Result.ok(workOrderService.approve(id, operatorId, remark));
    }

    // 驳回：POST /work-orders/1/reject  Body: {"operatorId":2,"reason":"描述不清，请补充照片"}
    @Operation(summary = "驳回工单", description = "SUBMITTED → REJECTED，必须填写 reason")
    @PostMapping("/{id}/reject")
    public Result<WorkOrder> reject(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        Long operatorId = toLong(body.get("operatorId"));
        String reason = (String) body.get("reason");
        return Result.ok(workOrderService.reject(id, operatorId, reason));
    }

    // 指派：POST /work-orders/1/assign  Body: {"operatorId":2,"handlerId":3}
    @Operation(summary = "指派处理人", description = "APPROVED → ASSIGNED，必须指定 handlerId")
    @PostMapping("/{id}/assign")
    public Result<WorkOrder> assign(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        Long operatorId = toLong(body.get("operatorId"));
        Long handlerId = toLong(body.get("handlerId"));
        return Result.ok(workOrderService.assign(id, handlerId, operatorId));
    }

    // 开始处理：POST /work-orders/1/start  Body: {"operatorId":3}
    @Operation(summary = "开始处理", description = "ASSIGNED → IN_PROGRESS")
    @PostMapping("/{id}/start")
    public Result<WorkOrder> start(@Parameter(description = "工单 id") @PathVariable Long id,
                                   @RequestBody Map<String, Object> body) {
        return Result.ok(workOrderService.start(id, toLong(body.get("operatorId"))));
    }

    // 完成：POST /work-orders/1/finish  Body: {"operatorId":3,"remark":"已更换电源，已开机正常"}
    @Operation(summary = "完成工单", description = "IN_PROGRESS → DONE")
    @PostMapping("/{id}/finish")
    public Result<WorkOrder> finish(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        Long operatorId = toLong(body.get("operatorId"));
        String remark = (String) body.getOrDefault("remark", "已完成");
        return Result.ok(workOrderService.finish(id, operatorId, remark));
    }

    // 流转记录：GET /work-orders/1/logs
    @Operation(summary = "查流转记录", description = "按时间顺序返回这张工单的全部状态变化")
    @GetMapping("/{id}/logs")
    public Result<List<WorkOrderLog>> logs(@Parameter(description = "工单 id") @PathVariable Long id) {
        return Result.ok(workOrderService.logs(id));
    }

    // 删除：DELETE /work-orders/1
    @Operation(summary = "删除工单", description = "删除后详情与列表缓存一并失效")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@Parameter(description = "工单 id") @PathVariable Long id) {
        workOrderService.deleteWorkOrder(id);
        return Result.ok();
    }

    private Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        return Long.valueOf(v.toString());
    }
}
