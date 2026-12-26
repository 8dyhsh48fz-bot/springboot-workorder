package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "审核通过请求")
public record ApproveRequest(

        @Schema(description = "操作人 id（必须是 APPROVER 角色）", example = "2")
        @NotNull(message = "操作人不能为空")
        Long operatorId,

        @Schema(description = "审核备注，不传或空白默认“审核通过”", example = "情况属实")
        @Size(max = 500, message = "备注最多 500 字")
        String remark) {

    /** remark 为 null 或空白时填默认值，避免流转日志里出现空备注。 */
    public ApproveRequest {
        if (remark == null || remark.isBlank()) {
            remark = "审核通过";
        }
    }
}
