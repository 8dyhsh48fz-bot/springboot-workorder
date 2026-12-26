package com.example.workorder.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.workorder.common.BusinessException;
import com.example.workorder.entity.User;
import com.example.workorder.enums.Role;
import com.example.workorder.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 登录校验测试：Mock UserMapper，不连数据库。
 * 种子 hash 与 workorder.sql 中三个种子用户的密码哈希保持一致，
 * 单独用一条用例锁死“sql 里的 hash 能通过 123456 校验”，
 * 防止改脚本时把 hash 改坏导致种子账号登不上。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("UserService 登录校验")
class UserServiceImplTest {

    /** 与 workorder.sql 种子数据一致的 BCrypt hash，明文为 123456。 */
    static final String SEED_PASSWORD_HASH =
            "$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW";

    @Mock
    private UserMapper userMapper;

    private UserServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        // LambdaQueryWrapper 解析 User::getUsername 需要 TableInfo，
        // 无 Spring/MyBatis 环境时手动初始化
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
    }

    @BeforeEach
    void setUp() {
        service = new UserServiceImpl(userMapper);
    }

    private User seedUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("zhangsan");
        user.setPassword(SEED_PASSWORD_HASH);
        user.setRole(Role.APPLICANT);
        return user;
    }

    @Test
    @DisplayName("workorder.sql 中的种子 BCrypt hash 能通过 123456 校验")
    void seedHashMatchesPlainPassword() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        assertTrue(encoder.matches("123456", SEED_PASSWORD_HASH));
    }

    @Test
    @DisplayName("用户名密码正确登录成功")
    void loginSuccess() {
        User user = seedUser();
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(user);

        User result = service.login("zhangsan", "123456");

        assertSame(user, result);
        assertEquals(Role.APPLICANT, result.getRole());
    }

    @Test
    @DisplayName("密码错误抛业务异常")
    void loginWrongPassword() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(seedUser());

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.login("zhangsan", "wrong-password"));

        assertEquals("用户名或密码错误", e.getMessage());
    }

    @Test
    @DisplayName("用户不存在抛与密码错误相同的提示（不泄露用户名是否存在）")
    void loginUserNotFound() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.login("nobody", "123456"));

        assertEquals("用户名或密码错误", e.getMessage());
    }

    @Test
    @DisplayName("用户名或密码为空白直接抛异常，不查库")
    void loginBlankParameters() {
        assertThrows(BusinessException.class, () -> service.login("", "123456"));
        assertThrows(BusinessException.class, () -> service.login("zhangsan", "  "));
        assertThrows(BusinessException.class, () -> service.login(null, null));
        verify(userMapper, never()).selectOne(any(Wrapper.class));
    }
}
