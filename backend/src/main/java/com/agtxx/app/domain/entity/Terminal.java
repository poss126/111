package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 商户终端 */
@Data
@TableName("terminal")
public class Terminal {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String terminalNo;
    private Long merchantId;
    private String location;

    /** ACTIVE / REVOKED / FORGED / LEAKED */
    private String status;

    /** 当前生效的密钥版本（对应 signing_key.key_version） */
    private Integer currentKeyVersion;

    private LocalDateTime keyRotatedAt;
    private String fingerprintSha256;
    private String note;
    private LocalDateTime createdAt;
}