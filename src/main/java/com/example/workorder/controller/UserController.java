package com.example.workorder.controller;

import com.example.workorder.common.Result;
import com.example.workorder.dto.LoginRequest;
import com.example.workorder.dto.LoginResponse;
import com.example.workorder.dto.RegisterRequest;
import com.example.workorder.dto.UserVO;
import com.example.workorder.security.AuthUser;
import com.example.workorder.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "用户认证", description = "登录签发 JWT、申请人注册、获取当前用户信息")
@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @Operation(summary = "登录", description = "校验用户名密码（BCrypt），签发 Bearer JWT 令牌")
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(userService.login(request.username(), request.password()));
    }

    @Operation(summary = "注册申请人账号", description = "固定注册为 APPLICANT 角色，密码以 BCrypt 哈希存储")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Result<UserVO> register(@Valid @RequestBody RegisterRequest request) {
        return Result.ok(userService.register(request));
    }

    @Operation(summary = "当前用户信息", description = "从 JWT 解析当前登录用户并查询最新资料")
    @GetMapping("/me")
    public Result<UserVO> me(@AuthenticationPrincipal AuthUser currentUser) {
        return Result.ok(userService.getProfile(currentUser.id()));
    }
}
