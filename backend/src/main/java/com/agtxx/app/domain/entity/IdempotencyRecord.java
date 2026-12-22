package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 幂等记录：唯一键 (biz_type, biz_no) */
@Data
@TableName("idempotency_record")
public class IdempotencyRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String bizType;
    private String bizNo;

    /** SHA-256(规范化请求体) */
    private String requestHash;

    /** 首次响应快照 */
    private String responseSnapshot;

    private LocalDateTime createdAt;
}