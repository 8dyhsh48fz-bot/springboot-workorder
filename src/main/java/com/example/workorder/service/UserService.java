package com.example.workorder.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.workorder.entity.User;

public interface UserService extends IService<User> {
    User login(String username, String password);
}
