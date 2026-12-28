package com.example.workorder.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.workorder.common.BusinessException;
import com.example.workorder.config.AppProperties;
import com.example.workorder.dto.LoginResponse;
import com.example.workorder.dto.RegisterRequest;
import com.example.workorder.dto.UserVO;
import com.example.workorder.entity.User;
import com.example.workorder.enums.Role;
import com.example.workorder.mapper.UserMapper;
import com.example.workorder.security.AuthUser;
import com.example.workorder.security.JwtService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserService 登录、JWT 签发与注册校验")
class UserServiceImplTest {

    static final String SEED_PASSWORD_HASH =
            "$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW";

    @Mock
    private UserMapper userMapper;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private UserServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
    }

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        AppProperties props = new AppProperties();
        jwtService = new JwtService(props);
        service = new UserServiceImpl(userMapper, passwordEncoder, jwtService);
    }

    private User seedUser() {
        User user = new User();
        user.setId(1L);
        user.setUsername("applicant");
        user.setRealName("报修用户A");
        user.setPassword(SEED_PASSWORD_HASH);
        user.setRole(Role.APPLICANT);
        return user;
    }

    @Test
    @DisplayName("workorder.sql 中的种子 BCrypt hash 能通过 123456 校验")
    void seedHashMatchesPlainPassword() {
        assertTrue(passwordEncoder.matches("123456", SEED_PASSWORD_HASH));
    }

    @Test
    @DisplayName("登录成功签发有效 JWT 且返回脱敏 UserVO")
    void loginSuccessIssuesValidJwt() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(seedUser());

        LoginResponse response = service.login("applicant", "123456");

        assertNotNull(response.token());
        assertEquals("Bearer", response.tokenType());
        assertEquals("applicant", response.user().username());
        assertEquals(Role.APPLICANT, response.user().role());

        AuthUser parsed = jwtService.parseToken(response.token()).orElseThrow();
        assertEquals(1L, parsed.id());
        assertEquals("applicant", parsed.username());
        assertEquals(Role.APPLICANT, parsed.role());
    }

    @Test
    @DisplayName("密码错误或用户不存在返回 401 且提示一致")
    void loginWrongPasswordOrMissingUser() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(seedUser());
        BusinessException e1 = assertThrows(BusinessException.class,
                () -> service.login("applicant", "wrong"));
        assertEquals(401, e1.getCode());

        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        BusinessException e2 = assertThrows(BusinessException.class,
                () -> service.login("nobody", "123456"));
        assertEquals(401, e2.getCode());
        assertEquals(e1.getMessage(), e2.getMessage());
    }

    @Test
    @DisplayName("注册强制固定为 APPLICANT 且 BCrypt 加密存储")
    void registerForcesApplicantAndHashesPassword() {
        when(userMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(userMapper.insert(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(10L);
            return 1;
        });

        UserVO vo = service.register(new RegisterRequest("newuser", "secret123", "新用户", "13800001234"));

        assertEquals(10L, vo.id());
        assertEquals(Role.APPLICANT, vo.role());
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        assertTrue(passwordEncoder.matches("secret123", captor.getValue().getPassword()));
    }

    @Test
    @DisplayName("重复用户名注册抛 409 冲突")
    void registerDuplicateThrows409() {
        when(userMapper.selectCount(any(Wrapper.class))).thenReturn(1L);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.register(new RegisterRequest("applicant", "secret123", "重复", null)));

        assertEquals(409, e.getCode());
        verify(userMapper, never()).insert(any(User.class));
    }
}
