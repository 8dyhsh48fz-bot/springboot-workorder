package com.example.workorder.controller;

import com.example.workorder.common.BusinessException;
import com.example.workorder.common.Result;
import com.example.workorder.dto.ApproveRequest;
import com.example.workorder.dto.AssignRequest;
import com.example.workorder.dto.CreateWorkOrderRequest;
import com.example.workorder.dto.FinishRequest;
import com.example.workorder.dto.PageResult;
import com.example.workorder.dto.RejectRequest;
import com.example.workorder.dto.StartRequest;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.service.WorkOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 只负责接请求、做参数校验、调 Service、包 Result，不写业务规则。
 * 业务规则（状态能不能转、角色够不够、驳回要不要理由）都在 Service 里。
 *
 * <p>当前用请求体里的 operatorId / applicantId 代表操作人并在 Service 校验角色；
 * 接入 JWT/Session 后改为从鉴权上下文取，接口字段随之去掉。
 *
 * <p>@Tag / @Operation 是 Swagger 文档注解，启动后在 /swagger-ui.html 能看到并直接试调。
 */
@Tag(name = "工单管理", description = "报修工单的提交、审核、指派、处理、完成与查询")
@Validated
@RestController
@RequestMapping("/work-orders")
public class WorkOrderController {

    private final WorkOrderService workOrderService;

    public WorkOrderController(WorkOrderService workOrderService) {
        this.workOrderService = workOrderService;
    }

    // 提交：POST /work-orders
    // Body: {"applicantId":1,"title":"信息楼302电脑无法开机","description":"按电源没反应","category":"设备","location":"信息楼302","priority":"HIGH"}
    @Operation(summary = "提交工单", description = "申请人（APPLICANT）新建工单，初始状态 SUBMITTED（待审核）")
    @PostMapping
    public Result<WorkOrder> create(@Valid @RequestBody CreateWorkOrderRequest request) {
        WorkOrder order = new WorkOrder();
        order.setTitle(request.title());
        order.setDescription(request.description());
        order.setCategory(request.category());
        order.setLocation(request.location());
        order.setPriority(request.priority());
        return Result.ok(workOrderService.create(order, request.applicantId()));
    }

    // 查一个：GET /work-orders/1
    @Operation(summary = "查工单详情", description = "走缓存：同一 id 重复查询直接返回缓存，工单流转/删除后缓存失效；不存在返回 404")
    @GetMapping("/{id}")
    public Result<WorkOrder> getOne(@Parameter(description = "工单 id") @PathVariable Long id) {
        WorkOrder order = workOrderService.getDetail(id);
        if (order == null) {
            throw new BusinessException(404, "工单不存在");
        }
        return Result.ok(order);
    }

    // 分页查：GET /work-orders?page=1&size=10&keyword=电脑&status=SUBMITTED&applicantId=1
    // status 传枚举名：SUBMITTED / APPROVED / REJECTED / ASSIGNED / IN_PROGRESS / DONE
    @Operation(summary = "分页查工单列表", description = "可按关键字、状态、申请人筛选；相同条件的查询走缓存")
    @GetMapping
    public Result<PageResult<WorkOrder>> list(
            @Parameter(description = "页码，从 1 开始")
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码最小为 1") long page,
            @Parameter(description = "每页条数，1-100")
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数最小为 1")
            @Max(value = 100, message = "每页条数最多 100") long size,
            @Parameter(description = "关键字，匹配标题/描述/地点") @RequestParam(required = false) String keyword,
            @Parameter(description = "状态枚举名，如 SUBMITTED") @RequestParam(required = false) WorkOrderStatus status,
            @Parameter(description = "申请人 id") @RequestParam(required = false) Long applicantId) {
        return Result.ok(workOrderService.pageList(page, size, keyword, status, applicantId));
    }

    // 审核通过：POST /work-orders/1/approve  Body: {"operatorId":2,"remark":"情况属实"}
    @Operation(summary = "审核通过", description = "审核员（APPROVER）：SUBMITTED → APPROVED（待指派）")
    @PostMapping("/{id}/approve")
    public Result<WorkOrder> approve(@Parameter(description = "工单 id") @PathVariable Long id,
                                     @Valid @RequestBody ApproveRequest request) {
        return Result.ok(workOrderService.approve(id, request.operatorId(), request.remark()));
    }

    // 驳回：POST /work-orders/1/reject  Body: {"operatorId":2,"reason":"描述不清，请补充照片"}
    @Operation(summary = "驳回工单", description = "审核员（APPROVER）：SUBMITTED → REJECTED，必须填写 reason")
    @PostMapping("/{id}/reject")
    public Result<WorkOrder> reject(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @Valid @RequestBody RejectRequest request) {
        return Result.ok(workOrderService.reject(id, request.operatorId(), request.reason()));
    }

    // 指派：POST /work-orders/1/assign  Body: {"operatorId":2,"handlerId":3}
    @Operation(summary = "指派处理人", description = "审核员（APPROVER）：APPROVED → ASSIGNED，handlerId 必须是处理员（HANDLER）")
    @PostMapping("/{id}/assign")
    public Result<WorkOrder> assign(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @Valid @RequestBody AssignRequest request) {
        return Result.ok(workOrderService.assign(id, request.handlerId(), request.operatorId()));
    }

    // 开始处理：POST /work-orders/1/start  Body: {"operatorId":3}
    @Operation(summary = "开始处理", description = "处理人本人：ASSIGNED → IN_PROGRESS")
    @PostMapping("/{id}/start")
    public Result<WorkOrder> start(@Parameter(description = "工单 id") @PathVariable Long id,
                                   @Valid @RequestBody StartRequest request) {
        return Result.ok(workOrderService.start(id, request.operatorId()));
    }

    // 完成：POST /work-orders/1/finish  Body: {"operatorId":3,"remark":"已更换电源，已开机正常"}
    @Operation(summary = "完成工单", description = "处理人本人：IN_PROGRESS → DONE")
    @PostMapping("/{id}/finish")
    public Result<WorkOrder> finish(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @Valid @RequestBody FinishRequest request) {
        return Result.ok(workOrderService.finish(id, request.operatorId(), request.remark()));
    }

    // 流转记录：GET /work-orders/1/logs
    @Operation(summary = "查流转记录", description = "按时间顺序返回这张工单的全部状态变化")
    @GetMapping("/{id}/logs")
    public Result<List<WorkOrderLog>> logs(@Parameter(description = "工单 id") @PathVariable Long id) {
        return Result.ok(workOrderService.logs(id));
    }

    // 删除：DELETE /work-orders/1?operatorId=1
    @Operation(summary = "删除工单",
            description = "逻辑删除。仅申请人本人或审核员（APPROVER）可删，且仅限待审核（SUBMITTED）"
                    + "或已驳回（REJECTED）状态；删除后详情与列表缓存一并失效")
    @DeleteMapping("/{id}")
    public Result<Void> delete(
            @Parameter(description = "工单 id") @PathVariable Long id,
            @Parameter(description = "操作人 id（申请人本人或审核员）", required = true)
            @RequestParam Long operatorId) {
        workOrderService.deleteWorkOrder(id, operatorId);
        return Result.ok();
    }
}
