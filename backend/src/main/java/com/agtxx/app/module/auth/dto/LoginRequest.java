package com.agtxx.app.module.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank(message = "账号不能为空") @Size(max = 64) String username,
        @NotBlank(message = "密码不能为空") @Size(max = 128) String password) {
}
