package com.example.workorder.service;

import com.example.workorder.dto.CreateWorkOrderRequest;
import com.example.workorder.dto.PageResult;
import com.example.workorder.dto.WorkOrderSummaryVO;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.WorkOrderStatus;
import com.example.workorder.security.AuthUser;

import java.util.List;

/**
 * 工单核心业务接口：状态机流转、权限校验、日志审计、缓存查询与统计概览。
 */
public interface WorkOrderService {

    WorkOrder create(CreateWorkOrderRequest request, AuthUser operator);

    WorkOrder approve(Long id, AuthUser operator, String remark);

    WorkOrder reject(Long id, AuthUser operator, String reason);

    WorkOrder assign(Long id, Long handlerId, AuthUser operator);

    WorkOrder start(Long id, AuthUser operator);

    WorkOrder finish(Long id, AuthUser operator, String remark);

    WorkOrder cancel(Long id, AuthUser operator, String reason);

    WorkOrder getDetail(Long id, AuthUser viewer);

    PageResult<WorkOrder> pageList(long page, long size, String keyword,
                                   WorkOrderStatus status, Long applicantId, AuthUser viewer);

    List<WorkOrderLog> logs(Long workOrderId, AuthUser viewer);

    boolean deleteWorkOrder(Long id, AuthUser operator);

    WorkOrderSummaryVO summary(AuthUser viewer);
}
