package com.agtxx.app.module.auth.controller;

import com.agtxx.app.common.Result;
import com.agtxx.app.module.auth.dto.LoginRequest;
import com.agtxx.app.module.auth.dto.LoginResponse;
import com.agtxx.app.module.auth.dto.UserView;
import com.agtxx.app.module.auth.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    @GetMapping("/me")
    public Result<UserView> me() {
        return Result.ok(authService.me());
    }
}
