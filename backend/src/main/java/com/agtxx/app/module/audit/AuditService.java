package com.agtxx.app.module.audit;

import com.agtxx.app.domain.entity.AuditLog;
import com.agtxx.app.domain.mapper.AuditLogMapper;
import com.agtxx.app.security.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 审计日志：差错处理、密钥轮换、强制退款等敏感操作必须留痕 */
@Service
public class AuditService {

    private final AuditLogMapper auditLogMapper;

    public AuditService(AuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    public void record(String action, String targetType, String targetId, String detail) {
        AuthContext.CurrentUser user = AuthContext.current();
        AuditLog log = new AuditLog();
        log.setActor(user != null ? user.username() : "system");
        log.setActorRole(user != null && user.roles() != null ? String.join(",", user.roles()) : null);
        log.setAction(action);
        log.setTargetType(targetType);
        log.setTargetId(targetId);
        log.setDetail(detail);
        log.setIp(clientIp());
        auditLogMapper.insert(log);
    }

    private String clientIp() {
        try {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                HttpServletRequest req = attrs.getRequest();
                String forwarded = req.getHeader("X-Forwarded-For");
                if (forwarded != null && !forwarded.isBlank()) {
                    return forwarded.split(",")[0].trim();
                }
                return req.getRemoteAddr();
            }
        } catch (RuntimeException ignored) {
            // 非 Web 线程（定时任务等）不记录 IP
        }
        return null;
    }
}