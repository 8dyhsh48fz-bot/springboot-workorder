package com.example.workorder.dto;

import com.example.workorder.enums.Priority;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 提交工单请求：申请人身份从 JWT 安全上下文读取，禁止客户端传入伪造字段。
 */
@Schema(description = "提交工单请求")
public record CreateWorkOrderRequest(

        @Schema(description = "标题", example = "信息楼302设备无法开机")
        @NotBlank(message = "标题不能为空")
        @Size(max = 200, message = "标题最多 200 字")
        String title,

        @Schema(description = "问题描述", example = "按电源没反应，指示灯不亮")
        @NotBlank(message = "问题描述不能为空")
        @Size(max = 2000, message = "问题描述最多 2000 字")
        String description,

        @Schema(description = "类别：水电 / 网络 / 设备 / 其他", example = "设备")
        @Size(max = 20, message = "类别最多 20 字")
        String category,

        @Schema(description = "地点", example = "信息楼302")
        @Size(max = 100, message = "地点最多 100 字")
        String location,

        @Schema(description = "优先级：LOW / NORMAL / HIGH / URGENT，不传默认 NORMAL", example = "HIGH")
        Priority priority) {
}
