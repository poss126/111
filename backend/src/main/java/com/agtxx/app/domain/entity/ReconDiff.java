package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 对账差错单 */
@Data
@TableName("recon_diff")
public class ReconDiff {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String batchNo;
    private String channelTxnNo;
    private String platformTxnNo;

    /** LONG 长款 / SHORT 短款 / AMOUNT 金额不符 / STATUS 状态不符 */
    private String diffType;

    private Long platformAmountCent;
    private Long channelAmountCent;
    private String platformStatus;
    private String channelStatus;

    /** 渠道原始文件行号 */
    private Integer rawLineNo;

    /** OPEN / HANDLED / CLOSED */
    private String status;

    private String handler;
    private LocalDateTime handledAt;

    /** SUPPLEMENT 补单 / REVERSE 冲正 / HANG 挂账 / CLOSE 关闭 */
    private String handleType;

    private String remark;
    private LocalDateTime createdAt;
}