package com.agtxx.app.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 六个漏洞的修复开关；vuln 全 false，fixed 全 true（配置在 application-{vuln,fixed}.yml） */
@Component
public class FixSwitch {

    private final Map<String, Boolean> flags;

    public FixSwitch(
            @Value("${security.fix.v1:false}") boolean v1,
            @Value("${security.fix.v2:false}") boolean v2,
            @Value("${security.fix.v3:false}") boolean v3,
            @Value("${security.fix.v4:false}") boolean v4,
            @Value("${security.fix.v5:false}") boolean v5,
            @Value("${security.fix.v6:false}") boolean v6) {
        this.flags = Map.of("V1", v1, "V2", v2, "V3", v3, "V4", v4, "V5", v5, "V6", v6);
    }

    public boolean on(String vulnId) {
        return flags.getOrDefault(vulnId.toUpperCase(), false);
    }
}
