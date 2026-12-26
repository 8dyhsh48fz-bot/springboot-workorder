package com.example.workorder.controller;

import com.example.workorder.common.Result;
import com.example.workorder.entity.User;
import com.example.workorder.service.UserService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    // 登录：POST /users/login  Body: {"username":"zhangsan","password":"123456"}
    // 返回用户信息（含 id 和 role，后面调工单接口时当 operatorId / applicantId 用）
    @PostMapping("/login")
    public Result<User> login(@RequestBody Map<String, String> body) {
        User user = userService.login(body.get("username"), body.get("password"));
        user.setPassword(null); // 密码不要返回给前端
        return Result.ok(user);
    }
}
