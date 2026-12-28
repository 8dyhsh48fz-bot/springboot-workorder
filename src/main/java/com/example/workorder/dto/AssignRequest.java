package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "指派处理人请求")
public record AssignRequest(

        @Schema(description = "处理人 id（必须是 HANDLER 角色）", example = "3")
        @NotNull(message = "指派必须指定处理人")
        Long handlerId) {
}
