package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "登录请求")
public record LoginRequest(

        @Schema(description = "登录名", example = "zhangsan")
        @NotBlank(message = "用户名不能为空")
        @Size(max = 50, message = "用户名最多 50 字")
        String username,

        @Schema(description = "密码", example = "123456")
        @NotBlank(message = "密码不能为空")
        @Size(max = 100, message = "密码最多 100 字")
        String password) {
}
