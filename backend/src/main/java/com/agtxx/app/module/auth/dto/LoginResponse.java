package com.agtxx.app.module.auth.dto;

public record LoginResponse(String token, UserView user) {
}
