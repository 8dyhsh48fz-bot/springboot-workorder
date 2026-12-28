package com.example.workorder.dto;

import com.example.workorder.entity.User;
import com.example.workorder.enums.Role;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "用户信息视图（不含密码）")
public record UserVO(
        Long id,
        String username,
        String realName,
        Role role,
        String phone,
        LocalDateTime createTime) {

    public static UserVO from(User user) {
        return new UserVO(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getRole(),
                user.getPhone(),
                user.getCreateTime());
    }
}
