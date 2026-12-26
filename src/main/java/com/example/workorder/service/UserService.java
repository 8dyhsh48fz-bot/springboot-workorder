package com.example.workorder.service;

import com.example.workorder.entity.User;

/** 用户业务接口：只暴露业务方法，不继承 MyBatis-Plus 的 IService。 */
public interface UserService {

    /** 登录校验：用户名不存在或密码不对统一抛“用户名或密码错误”，不泄露是哪一项错。 */
    User login(String username, String password);
}
