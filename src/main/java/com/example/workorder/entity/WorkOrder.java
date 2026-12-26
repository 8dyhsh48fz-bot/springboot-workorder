package com.example.workorder.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.example.workorder.enums.Priority;
import com.example.workorder.enums.WorkOrderStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 工单：一张报修单就是一行。
 * 比如：标题“信息楼302电脑无法开机”，地点、类别、优先级、状态、申请人、处理人。
 *
 * <p>实现 Serializable：对象会被放进缓存，序列化是进缓存的基本要求；
 * Redis 模式实际用 JSON 序列化，见 CacheConfig。
 *
 * <p>删除走逻辑删除（{@code deleted} 字段 + {@code @TableLogic}）：
 * 删除只是把 deleted 置 1，查询自动过滤已删除行，
 * 流转日志因此始终能追溯到原工单，不会变成孤儿记录。
 */
@Schema(description = "工单")
@TableName("work_order")
public class WorkOrder implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;
    private String description;
    /** 类别：水电 / 网络 / 设备 / 其他 */
    private String category;
    private String location;
    private Priority priority;
    private WorkOrderStatus status;
    private Long applicantId;
    private Long handlerId;
    private String rejectReason;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private LocalDateTime completeTime;

    /** 逻辑删除标记：0 未删除，1 已删除。不出现在接口返回与缓存 JSON 中。 */
    @TableLogic
    @JsonIgnore
    private Integer deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public Priority getPriority() { return priority; }
    public void setPriority(Priority priority) { this.priority = priority; }

    public WorkOrderStatus getStatus() { return status; }
    public void setStatus(WorkOrderStatus status) { this.status = status; }

    public Long getApplicantId() { return applicantId; }
    public void setApplicantId(Long applicantId) { this.applicantId = applicantId; }

    public Long getHandlerId() { return handlerId; }
    public void setHandlerId(Long handlerId) { this.handlerId = handlerId; }

    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }

    public LocalDateTime getCompleteTime() { return completeTime; }
    public void setCompleteTime(LocalDateTime completeTime) { this.completeTime = completeTime; }

    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
}
