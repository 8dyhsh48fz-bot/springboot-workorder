package com.example.workorder.controller;

import com.example.workorder.common.Result;
import com.example.workorder.dto.ApproveRequest;
import com.example.workorder.dto.AssignRequest;
import com.example.workorder.dto.CancelRequest;
import com.example.workorder.dto.CreateWorkOrderRequest;
import com.example.workorder.dto.FinishRequest;
import com.example.workorder.dto.PageResult;
import com.example.workorder.dto.RejectRequest;
import com.example.workorder.dto.WorkOrderSummaryVO;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.security.AuthUser;
import com.example.workorder.service.WorkOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
 * 工单管理接口：所有操作人身份均来自 JWT 安全上下文（{@link AuthUser}），
 * 由 {@code @PreAuthorize} + Service 层双重校验角色与归属权限。
 */
@Tag(name = "工单管理", description = "报修工单的提交、审核、指派、处理、取消、统计与查询")
@Validated
@RestController
@RequestMapping("/work-orders")
public class WorkOrderController {

    private final WorkOrderService workOrderService;

    public WorkOrderController(WorkOrderService workOrderService) {
        this.workOrderService = workOrderService;
    }

    @Operation(summary = "提交工单", description = "仅 APPLICANT：新建工单，初始状态 SUBMITTED，并计算 SLA 响应截止时间")
    @PreAuthorize("hasRole('APPLICANT')")
    @PostMapping
    public Result<WorkOrder> create(@Valid @RequestBody CreateWorkOrderRequest request,
                                    @AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.create(request, currentUser));
    }

    @Operation(summary = "工单状态与 SLA 概览", description = "按当前用户角色统计各状态工单数及 SLA 升级数")
    @GetMapping("/summary")
    public Result<WorkOrderSummaryVO> summary(@AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.summary(currentUser));
    }

    @Operation(summary = "查工单详情", description = "走缓存；申请人仅可查看本人提交的工单，不存在返回 404")
    @GetMapping("/{id}")
    public Result<WorkOrder> getOne(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.getDetail(id, currentUser));
    }

    @Operation(summary = "分页查工单列表", description = "申请人自动隔离仅查本人；走条件防碰撞缓存")
    @GetMapping
    public Result<PageResult<WorkOrder>> list(
            @Parameter(description = "页码，从 1 开始")
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码最小为 1") long page,
            @Parameter(description = "每页条数，1-100")
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数最小为 1")
            @Max(value = 100, message = "每页条数最多 100") long size,
            @Parameter(description = "关键字，匹配标题/描述/地点") @RequestParam(required = false) String keyword,
            @Parameter(description = "状态枚举名，如 SUBMITTED") @RequestParam(required = false) WorkOrderStatus status,
            @Parameter(description = "申请人 id（审核员/处理员可用）") @RequestParam(required = false) Long applicantId,
            @AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.pageList(page, size, keyword, status, applicantId, currentUser));
    }

    @Operation(summary = "审核通过", description = "仅 APPROVER：SUBMITTED → APPROVED（待指派）")
    @PreAuthorize("hasRole('APPROVER')")
    @PostMapping("/{id}/approve")
    public Result<WorkOrder> approve(@Parameter(description = "工单 id") @PathVariable Long id,
                                     @Valid @RequestBody(required = false) ApproveRequest request,
                                     @AuthenticationPrincipal AuthUser currentUser) {
        String remark = request == null ? "审核通过" : request.remark();
        return Result.ok(workOrderService.approve(id, currentUser, remark));
    }

    @Operation(summary = "驳回工单", description = "仅 APPROVER：SUBMITTED → REJECTED，必须填写 reason")
    @PreAuthorize("hasRole('APPROVER')")
    @PostMapping("/{id}/reject")
    public Result<WorkOrder> reject(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @Valid @RequestBody RejectRequest request,
                                    @AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.reject(id, currentUser, request.reason()));
    }

    @Operation(summary = "指派处理人", description = "仅 APPROVER：APPROVED → ASSIGNED，handlerId 必须是 HANDLER")
    @PreAuthorize("hasRole('APPROVER')")
    @PostMapping("/{id}/assign")
    public Result<WorkOrder> assign(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @Valid @RequestBody AssignRequest request,
                                    @AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.assign(id, request.handlerId(), currentUser));
    }

    @Operation(summary = "开始处理", description = "仅指派的处理人本人：ASSIGNED → IN_PROGRESS")
    @PreAuthorize("hasRole('HANDLER')")
    @PostMapping("/{id}/start")
    public Result<WorkOrder> start(@Parameter(description = "工单 id") @PathVariable Long id,
                                   @AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.start(id, currentUser));
    }

    @Operation(summary = "完成工单", description = "仅指派的处理人本人：IN_PROGRESS → DONE")
    @PreAuthorize("hasRole('HANDLER')")
    @PostMapping("/{id}/finish")
    public Result<WorkOrder> finish(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @Valid @RequestBody(required = false) FinishRequest request,
                                    @AuthenticationPrincipal AuthUser currentUser) {
        String remark = request == null ? "已完成" : request.remark();
        return Result.ok(workOrderService.finish(id, currentUser, remark));
    }

    @Operation(summary = "取消工单", description = "申请人本人可取消待审核工单；审核员可取消待审核/待指派/已指派工单")
    @PreAuthorize("hasAnyRole('APPLICANT', 'APPROVER')")
    @PostMapping("/{id}/cancel")
    public Result<WorkOrder> cancel(@Parameter(description = "工单 id") @PathVariable Long id,
                                    @Valid @RequestBody(required = false) CancelRequest request,
                                    @AuthenticationPrincipal AuthUser currentUser) {
        String reason = request == null ? "主动取消" : request.reason();
        return Result.ok(workOrderService.cancel(id, currentUser, reason));
    }

    @Operation(summary = "查流转记录", description = "按时间顺序返回工单的全部状态变化及 SLA 升级记录")
    @GetMapping("/{id}/logs")
    public Result<List<WorkOrderLog>> logs(@Parameter(description = "工单 id") @PathVariable Long id,
                                           @AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(workOrderService.logs(id, currentUser));
    }

    @Operation(summary = "删除工单", description = "逻辑删除：仅申请人本人或审核员可删，且仅限待审核/已驳回/已取消状态")
    @PreAuthorize("hasAnyRole('APPLICANT', 'APPROVER')")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@Parameter(description = "工单 id") @PathVariable Long id,
                               @AuthenticationPrincipal AuthUser currentUser) {
        workOrderService.deleteWorkOrder(id, currentUser);
        return Result.ok();
    }
}
