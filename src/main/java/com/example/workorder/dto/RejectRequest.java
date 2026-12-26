package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "驳回工单请求")
public record RejectRequest(

        @Schema(description = "操作人 id（必须是 APPROVER 角色）", example = "2")
        @NotNull(message = "操作人不能为空")
        Long operatorId,

        @Schema(description = "驳回理由（必填）", example = "描述不清，请补充照片")
        @NotBlank(message = "驳回必须写理由")
        @Size(max = 500, message = "驳回理由最多 500 字")
        String reason) {
}
