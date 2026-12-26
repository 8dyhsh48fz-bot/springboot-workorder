package com.example.workorder.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.example.workorder.entity.WorkOrder;
import com.example.workorder.entity.WorkOrderLog;
import com.example.workorder.enums.WorkOrderStatus;

import java.util.List;

/**
 * 接口：只定义“能做什么”，不写“怎么做”。
 * 实现类 WorkOrderServiceImpl 负责具体逻辑。
 * Controller 只依赖这个接口，不直接依赖实现类，这就是面向接口编程。
 */
public interface WorkOrderService extends IService<WorkOrder> {

    WorkOrder create(WorkOrder order, Long applicantId);

    WorkOrder approve(Long id, Long operatorId, String remark);

    WorkOrder reject(Long id, Long operatorId, String reason);

    WorkOrder assign(Long id, Long handlerId, Long operatorId);

    WorkOrder start(Long id, Long operatorId);

    WorkOrder finish(Long id, Long operatorId, String remark);

    /**
     * 查工单详情（走缓存）。和 IService 自带的 getById 区别：
     * getById 每次都查数据库，内部状态流转判断必须用它拿最新状态；
     * getDetail 是给“看详情”用的读接口，允许走缓存。
     * 工单不存在时返回 null。
     */
    WorkOrder getDetail(Long id);

    Page<WorkOrder> pageList(long page, long size, String keyword, WorkOrderStatus status, Long applicantId);

    List<WorkOrderLog> logs(Long workOrderId);

    /** 删除工单（不存在抛 BusinessException），同时失效详情和列表缓存。 */
    boolean deleteWorkOrder(Long id);
}
