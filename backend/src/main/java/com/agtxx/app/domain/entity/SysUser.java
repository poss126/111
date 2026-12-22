package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 用户（四类角色：STUDENT / MERCHANT / FINANCE / ADMIN） */
@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;
    private String passwordHash;
    private String displayName;

    /** 单值角色 */
    private String role;

    private String payPasswordHash;
    private Integer payFailCount;
    private LocalDateTime lockedUntil;
    private Boolean enabled;
    private LocalDateTime createdAt;

    /** 表结构无此列，保留以兼容租户相关调用 */
    @TableField(exist = false)
    private Long tenantId;
}