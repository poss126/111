package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 终端 / 渠道签名密钥；支持 v1→v2 双活轮换 */
@Data
@TableName("signing_key")
public class SigningKey {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** TERMINAL / CHANNEL */
    private String ownerType;

    private Long ownerId;

    /** v1 / v2 */
    private String keyVersion;

    private String apiKey;

    /** HMAC 密钥；v1.1 起为密文 */
    private String secretCipher;

    /** ACTIVE / GRACE / REVOKED */
    private String status;

    private LocalDateTime effectiveFrom;

    /** 旧版本双活截止时间 */
    private LocalDateTime graceUntil;

    private LocalDateTime createdAt;
}