package com.agtxx.app.module.auth.dto;

import java.util.List;

public record UserView(Long id, String username, String displayName, List<String> roles, Long tenantId) {
}
