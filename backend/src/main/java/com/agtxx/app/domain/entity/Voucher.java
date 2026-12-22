package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 会计凭证头 */
@Data
@TableName("voucher")
public class Voucher {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String voucherNo;

    /** RECHARGE / CONSUME / REFUND / SETTLE / DIFF */
    private String bizType;

    private String bizNo;
    private LocalDate bizDate;

    /** 凭证金额（分） */
    private Long amountCent;

    private String summary;
    private String createdBy;
    private LocalDateTime createdAt;
}