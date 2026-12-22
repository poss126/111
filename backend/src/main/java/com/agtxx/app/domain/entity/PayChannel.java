package com.agtxx.app.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 支付渠道（本地模拟，不对接真实渠道） */
@Data
@TableName("pay_channel")
public class PayChannel {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** WECHAT / ALIPAY / UNIONPAY */
    private String channelCode;

    private String name;

    /** ACTIVE / DISABLED */
    private String status;

    private LocalDateTime createdAt;
}