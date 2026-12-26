package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "开始处理请求")
public record StartRequest(

        @Schema(description = "操作人 id（必须是该工单的处理人）", example = "3")
        @NotNull(message = "操作人不能为空")
        Long operatorId) {
}
