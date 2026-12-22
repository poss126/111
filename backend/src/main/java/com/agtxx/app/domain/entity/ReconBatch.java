package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 日终对账批次 */
@Data
@TableName("recon_batch")
public class ReconBatch {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String batchNo;
    private String channelCode;
    private LocalDate bizDate;
    private String fileName;

    /** 渠道文件行数 */
    private Integer totalCount;

    /** 渠道金额合计（分） */
    private Long totalAmountCent;

    private Integer matchedCount;
    private Integer diffCount;

    /** OPEN / CLOSED */
    private String status;

    private String importedBy;
    private LocalDateTime importedAt;
    private LocalDateTime closedAt;
}