package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "完成工单请求")
public record FinishRequest(

        @Schema(description = "完成备注，不传或空白默认“已完成”", example = "已更换电源模块，设备恢复运行")
        @Size(max = 500, message = "备注最多 500 字")
        String remark) {

    public FinishRequest {
        if (remark == null || remark.isBlank()) {
            remark = "已完成";
        }
    }
}
