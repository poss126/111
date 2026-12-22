package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 退款单 */
@Data
@TableName("refund_order")
public class RefundOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String refundNo;

    /** 原消费订单号 */
    private String orderNo;

    private String cardNo;
    private Long merchantId;

    /** 退款金额（分） */
    private Long amountCent;

    /** 按比例冲回的手续费（分） */
    private Long feeRefundCent;

    private String reason;

    /** SUCCESS / FAILED */
    private String status;

    private String operator;
    private LocalDateTime createdAt;
}