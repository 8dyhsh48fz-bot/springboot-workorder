package com.example.workorder.controller;

import com.example.workorder.common.Result;
import com.example.workorder.entity.User;
import com.example.workorder.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "用户", description = "登录（学习阶段最简版，后续接 JWT）")
@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    // 登录：POST /users/login  Body: {"username":"zhangsan","password":"123456"}
    // 返回用户信息（含 id 和 role，后面调工单接口时当 operatorId / applicantId 用）
    @Operation(summary = "登录", description = "校验用户名密码，返回用户信息（不含密码）")
    @PostMapping("/login")
    public Result<User> login(@RequestBody Map<String, String> body) {
        User user = userService.login(body.get("username"), body.get("password"));
        user.setPassword(null); // 密码不要返回给前端
        return Result.ok(user);
    }
}
