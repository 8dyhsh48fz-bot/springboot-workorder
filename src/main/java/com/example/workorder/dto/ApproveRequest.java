package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "审核通过请求")
public record ApproveRequest(

        @Schema(description = "审核备注，不传或空白默认“审核通过”", example = "情况属实，准予处理")
        @Size(max = 500, message = "备注最多 500 字")
        String remark) {

    public ApproveRequest {
        if (remark == null || remark.isBlank()) {
            remark = "审核通过";
        }
    }
}
