package com.agtxx.app.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwt;

    public JwtAuthFilter(JwtService jwt) {
        this.jwt = jwt;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        try {
            if (header != null && header.startsWith("Bearer ")) {
                try {
                    AuthContext.CurrentUser user = jwt.parse(header.substring(7));
                    AuthContext.set(user);
                    // 关键：角色必须转成 ROLE_ 前缀的权限，否则 @PreAuthorize 恒不通过
                    List<SimpleGrantedAuthority> authorities = user.roles() == null
                            ? List.of()
                            : user.roles().stream()
                                    .filter(r -> r != null && !r.isBlank())
                                    .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                                    .toList();
                    var auth = new UsernamePasswordAuthenticationToken(user, null, authorities);
                    SecurityContextHolder.getContext().setAuthentication(auth);
                } catch (RuntimeException ignored) {
                    // 无效/过期 token 按未登录处理，由 Security 的 401 入口统一响应
                }
            }
            chain.doFilter(req, res);
        } finally {
            AuthContext.clear();
            SecurityContextHolder.clearContext();
        }
    }
}