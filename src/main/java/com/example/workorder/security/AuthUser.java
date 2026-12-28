package com.example.workorder.security;

import com.example.workorder.enums.Role;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Collection;
import java.util.List;

/**
 * 鉴权上下文中的当前登录用户，由 JwtAuthenticationFilter 从 JWT 解析并注入。
 */
public record AuthUser(Long id, String username, String realName, Role role) {

    public Collection<? extends GrantedAuthority> authorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }
}
