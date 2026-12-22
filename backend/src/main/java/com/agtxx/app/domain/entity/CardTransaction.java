package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 卡账户流水（持卡人可见的交易明细） */
@Data
@TableName("card_transaction")
public class CardTransaction {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String txnNo;
    private String cardNo;
    private Long merchantId;
    private Long terminalId;
    private Long channelId;

    /** RECHARGE / CONSUME / REFUND / REVERSAL */
    private String txnType;

    /** 发生额（分），恒为正数，方向由 txnType 决定 */
    private Long amountCent;

    private Long balanceBeforeCent;
    private Long balanceAfterCent;

    /** 关联业务单号 */
    private String bizNo;

    /** SUCCESS / FAILED */
    private String status;

    private LocalDate bizDate;
    private String remark;
    private LocalDateTime createdAt;
}