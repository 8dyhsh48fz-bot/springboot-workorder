package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "登录响应")
public record LoginResponse(
        @Schema(description = "JWT 访问令牌") String token,
        @Schema(description = "令牌类型", example = "Bearer") String tokenType,
        @Schema(description = "有效期（秒）", example = "7200") long expiresInSeconds,
        @Schema(description = "当前登录用户信息") UserVO user) {
}
