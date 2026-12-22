package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 充值订单 */
@Data
@TableName("recharge_order")
public class RechargeOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String rechargeNo;
    private Long userId;
    private String cardNo;

    /** 下单金额（分） */
    private Long amountCent;

    private String channelCode;

    /** 渠道流水号，回调幂等键 */
    private String channelTxnNo;

    /** CREATED / PAID / CLOSED / REVERSED */
    private String status;

    private String payUrl;
    private LocalDateTime paidAt;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}