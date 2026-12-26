package com.example.workorder.controller;

import com.example.workorder.common.Result;
import com.example.workorder.dto.LoginRequest;
import com.example.workorder.entity.User;
import com.example.workorder.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "用户", description = "登录校验（BCrypt 密码哈希）")
@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    // 登录：POST /users/login  Body: {"username":"zhangsan","password":"123456"}
    // 返回用户信息（含 id 和 role，后面调工单接口时当 operatorId / applicantId 用）
    @Operation(summary = "登录", description = "校验用户名密码，返回用户信息（密码字段不返回）")
    @PostMapping("/login")
    public Result<User> login(@Valid @RequestBody LoginRequest request) {
        User user = userService.login(request.username(), request.password());
        // User.password 标了 WRITE_ONLY 不会序列化，这里再置空做双保险
        user.setPassword(null);
        return Result.ok(user);
    }
}
