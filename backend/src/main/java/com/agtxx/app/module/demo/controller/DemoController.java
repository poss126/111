package com.agtxx.app.module.demo.controller;

import com.agtxx.app.common.BizException;
import com.agtxx.app.common.Result;
import com.agtxx.app.security.AuthContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/demo")
public class DemoController {

    @GetMapping("/whoami")
    public Result<Map<String, Object>> whoami() {
        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", user.userId());
        body.put("username", user.username());
        body.put("roles", user.roles());
        body.put("tenantId", user.tenantId());
        return Result.ok(body);
    }
}
