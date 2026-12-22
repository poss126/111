package com.agtxx.app.module.auth.service;

import com.agtxx.app.common.BizException;
import com.agtxx.app.module.auth.dto.LoginRequest;
import com.agtxx.app.module.auth.dto.LoginResponse;
import com.agtxx.app.module.auth.dto.UserView;
import com.agtxx.app.domain.entity.SysUser;
import com.agtxx.app.domain.mapper.SysUserMapper;
import com.agtxx.app.security.AuthContext;
import com.agtxx.app.security.JwtService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

@Service
public class AuthService {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(SysUserMapper userMapper, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public LoginResponse login(LoginRequest request) {
        String username = request.username() == null ? "" : request.username().trim();
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (user == null || !Boolean.TRUE.equals(user.getEnabled())
                || request.password() == null
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BizException(401, "账号或密码错误");
        }
        List<String> roles = splitRoles(user.getRole());
        String token = jwtService.issue(user.getId(), user.getUsername(),
                new LinkedHashSet<>(roles), user.getTenantId());
        return new LoginResponse(token, view(user, roles));
    }

    public UserView me() {
        Long userId = AuthContext.requireUserId();
        SysUser user = userMapper.selectById(userId);
        if (user == null || !Boolean.TRUE.equals(user.getEnabled())) {
            throw new BizException(401, "用户不存在或已禁用");
        }
        return view(user, splitRoles(user.getRole()));
    }

    private UserView view(SysUser user, List<String> roles) {
        return new UserView(user.getId(), user.getUsername(), user.getDisplayName(), roles, user.getTenantId());
    }

    private List<String> splitRoles(String roles) {
        if (roles == null || roles.isBlank()) {
            return List.of();
        }
        // 种子里持卡人叫 CARD_HOLDER，代码统一按 STUDENT 判权限；ADMIN 继承全部角色
        List<String> list = Arrays.stream(roles.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(r -> "CARD_HOLDER".equals(r) ? "STUDENT" : r)
                .distinct()
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        if (list.contains("ADMIN")) {
            for (String extra : List.of("STUDENT", "MERCHANT", "FINANCE")) {
                if (!list.contains(extra)) {
                    list.add(extra);
                }
            }
        }
        return List.copyOf(list);
    }
}
