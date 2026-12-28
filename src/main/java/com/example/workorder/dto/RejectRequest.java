package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "驳回工单请求")
public record RejectRequest(

        @Schema(description = "驳回理由（必填）", example = "描述不清，请补充现场故障照片")
        @NotBlank(message = "驳回必须写理由")
        @Size(max = 500, message = "驳回理由最多 500 字")
        String reason) {
}
