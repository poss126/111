package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 审计日志（敏感操作留痕） */
@Data
@TableName("audit_log")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String actor;
    private String actorRole;

    /** 操作类型，如 DIFF_CLOSE / KEY_ROTATE / FORCE_REFUND */
    private String action;

    private String targetType;
    private String targetId;

    /** 请求摘要 / 变更前后值 */
    private String detail;

    private String ip;
    private LocalDateTime createdAt;
}