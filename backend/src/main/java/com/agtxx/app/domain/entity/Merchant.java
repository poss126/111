package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 商户 */
@Data
@TableName("merchant")
public class Merchant {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String merchantNo;
    private String name;

    /** CANTEEN / SUPERMARKET / PRINT / OTHER */
    private String category;

    /** 手续费万分比，60 = 0.6% */
    private Integer feeRateBp;

    /** ACTIVE / FROZEN / CLOSED */
    private String status;

    private LocalDateTime createdAt;
}