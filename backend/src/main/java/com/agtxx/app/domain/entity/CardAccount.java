package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 校园卡账户；金额一律为"分"（Long） */
@Data
@TableName("card_account")
public class CardAccount {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String cardNo;
    private Long userId;
    private String holderUsername;

    /** 当前余额（分） */
    private Long balanceCent;

    /** 期初余额（分）：期初 + Σ(收入-支出) == balanceCent */
    private Long openingBalanceCent;

    /** ACTIVE / FROZEN / LOST / CLOSED */
    private String status;

    /** 日累计消费上限（分） */
    private Long dailyLimitCent;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}