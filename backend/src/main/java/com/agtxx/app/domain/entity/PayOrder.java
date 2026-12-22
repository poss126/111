package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 消费订单（主扫 / 被扫） */
@Data
@TableName("pay_order")
public class PayOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;
    private String cardNo;
    private Long merchantId;
    private Long terminalId;

    /** 交易金额（分） */
    private Long amountCent;

    /** 手续费（分），按 merchant.fee_rate_bp 计 */
    private Long feeCent;

    /** 商户净额（分）= amountCent - feeCent */
    private Long netCent;

    /** MAIN_SCAN / REVERSE_SCAN */
    private String scanType;

    /** 动态付款码，60 秒一次性 */
    private String payCode;

    /** CREATED / PAID / CLOSED / REFUNDING / PARTIAL_REFUNDED / REFUNDED */
    private String status;

    /** 累计已退（分） */
    private Long refundedCent;

    private LocalDateTime paidAt;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}