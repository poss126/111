package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 会计分录（借贷明细） */
@Data
@TableName("ledger_entry")
public class LedgerEntry {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String voucherNo;

    /** 凭证内行号，从 1 开始 */
    private Integer lineNo;

    /** 1002 银行存款 / 2001 预收账款 / 2203 应付商户 / 6001 手续费 / 6602 差错损失 */
    private String accountCode;

    private String accountName;

    /** DEBIT 借 / CREDIT 贷 */
    private String dc;

    /** 金额（分） */
    private Long amountCent;

    private String cardNo;
    private Long merchantId;
    private LocalDate bizDate;
    private LocalDateTime createdAt;
}