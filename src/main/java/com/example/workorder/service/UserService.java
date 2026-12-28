package com.example.workorder.service;

import com.example.workorder.dto.LoginResponse;
import com.example.workorder.dto.RegisterRequest;
import com.example.workorder.dto.UserVO;

public interface UserService {

    LoginResponse login(String username, String password);

    UserVO register(RegisterRequest request);

    UserVO getProfile(Long userId);
}
