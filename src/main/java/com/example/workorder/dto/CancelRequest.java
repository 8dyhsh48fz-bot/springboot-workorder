package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "取消工单请求")
public record CancelRequest(

        @Schema(description = "取消原因，不传或空白默认“主动取消”", example = "设备重启后已恢复正常")
        @Size(max = 500, message = "取消原因最多 500 字")
        String reason) {

    public CancelRequest {
        if (reason == null || reason.isBlank()) {
            reason = "主动取消";
        }
    }
}
