package com.example.workorder.service;

import com.example.workorder.dto.PageResult;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.WorkOrderStatus;

import java.util.List;

/**
 * 工单业务接口：只暴露业务方法，不继承 MyBatis-Plus 的 IService。
 * 这样 Controller 无法绕过状态机、角色校验和缓存失效，
 * 直接调用 save / updateById / removeById 改数据。
 */
public interface WorkOrderService {

    /** 提交工单。applicantId 必须是 APPLICANT 角色；order 中只有标题/描述/类别/地点/优先级会被采用。 */
    WorkOrder create(WorkOrder order, Long applicantId);

    /** 审核通过：SUBMITTED -> APPROVED，operatorId 必须是 APPROVER。 */
    WorkOrder approve(Long id, Long operatorId, String remark);

    /** 驳回：SUBMITTED -> REJECTED，operatorId 必须是 APPROVER，reason 必填。 */
    WorkOrder reject(Long id, Long operatorId, String reason);

    /** 指派：APPROVED -> ASSIGNED，operatorId 必须是 APPROVER，handlerId 必须是 HANDLER。 */
    WorkOrder assign(Long id, Long handlerId, Long operatorId);

    /** 开始处理：ASSIGNED -> IN_PROGRESS，operatorId 必须是该工单的处理人。 */
    WorkOrder start(Long id, Long operatorId);

    /** 完成：IN_PROGRESS -> DONE，operatorId 必须是该工单的处理人。 */
    WorkOrder finish(Long id, Long operatorId, String remark);

    /**
     * 查工单详情（走缓存）。内部状态流转判断直查数据库拿最新状态，
     * 不走这个方法；getDetail 是给“看详情”用的读接口，允许走缓存。
     * 工单不存在时返回 null（由 Controller 转成 404）。
     */
    WorkOrder getDetail(Long id);

    /** 分页查询（走缓存）。page 从 1 开始，size 上限 100，超出范围自动规范化。 */
    PageResult<WorkOrder> pageList(long page, long size, String keyword,
                                   WorkOrderStatus status, Long applicantId);

    /** 查流转记录，按发生顺序返回。 */
    List<WorkOrderLog> logs(Long workOrderId);

    /**
     * 删除工单（逻辑删除）：仅申请人本人或 APPROVER 可删，
     * 且仅限 SUBMITTED / REJECTED 状态。删除后详情与列表缓存一并失效。
     */
    boolean deleteWorkOrder(Long id, Long operatorId);
}
