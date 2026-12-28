package com.example.workorder.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "申请人注册请求（固定注册为 APPLICANT 角色）")
public record RegisterRequest(

        @Schema(description = "登录名", example = "newuser")
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 50, message = "用户名长度需在 3-50 字符之间")
        String username,

        @Schema(description = "密码", example = "123456")
        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度需在 6-64 字符之间")
        String password,

        @Schema(description = "显示名称", example = "报修用户E")
        @NotBlank(message = "姓名不能为空")
        @Size(max = 50, message = "姓名最多 50 字")
        String realName,

        @Schema(description = "联系电话", example = "13800000099")
        @Size(max = 20, message = "电话最多 20 字")
        String phone) {
}
