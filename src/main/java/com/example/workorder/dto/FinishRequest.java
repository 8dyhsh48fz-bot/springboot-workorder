package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "完成工单请求")
public record FinishRequest(

        @Schema(description = "操作人 id（必须是该工单的处理人）", example = "3")
        @NotNull(message = "操作人不能为空")
        Long operatorId,

        @Schema(description = "完成备注，不传或空白默认“已完成”", example = "已更换电源，已开机正常")
        @Size(max = 500, message = "备注最多 500 字")
        String remark) {

    /** remark 为 null 或空白时填默认值，避免流转日志里出现空备注。 */
    public FinishRequest {
        if (remark == null || remark.isBlank()) {
            remark = "已完成";
        }
    }
}
