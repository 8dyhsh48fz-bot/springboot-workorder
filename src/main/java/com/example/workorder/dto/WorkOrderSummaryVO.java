package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "工单状态与 SLA 概览统计")
public record WorkOrderSummaryVO(
        long total,
        long submitted,
        long approved,
        long assigned,
        long inProgress,
        long done,
        long rejected,
        long cancelled,
        long slaEscalated) {
}
