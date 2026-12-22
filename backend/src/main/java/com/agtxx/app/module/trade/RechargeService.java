package com.agtxx.app.module.trade;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.CardAccount;
import com.agtxx.app.domain.entity.PayChannel;
import com.agtxx.app.domain.entity.RechargeOrder;
import com.agtxx.app.domain.mapper.PayChannelMapper;
import com.agtxx.app.domain.mapper.RechargeOrderMapper;
import com.agtxx.app.module.card.CardService;
import com.agtxx.app.module.ledger.VoucherService;
import com.agtxx.app.security.AuthContext;
import com.agtxx.app.security.FixSwitch;
import com.agtxx.app.support.BizNo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 充值：下单 + 渠道回调。
 *
 * 漏洞分布：
 *  V1 金额篡改：vuln 用回调报文 amountCent 入账，不与订单金额比对
 *  V3 重放    ：vuln 无 nonce/时间窗，且不写 channel_txn_no（唯一索引失效）
 *  V5 验签缺失：vuln 只判 sign 非空
 */
@Service
public class RechargeService {

    /** 单笔充值上限 5000 元（fixed 生效） */
    private static final long MAX_SINGLE_CENT = 500_000L;

    private final RechargeOrderMapper orderMapper;
    private final PayChannelMapper channelMapper;
    private final CardService cardService;
    private final AccountService accountService;
    private final VoucherService voucherService;
    private final IdempotencyService idempotency;
    private final SignService signService;
    private final FixSwitch fix;

    public RechargeService(RechargeOrderMapper orderMapper, PayChannelMapper channelMapper,
                           CardService cardService, AccountService accountService,
                           VoucherService voucherService, IdempotencyService idempotency,
                           SignService signService, FixSwitch fix) {
        this.orderMapper = orderMapper;
        this.channelMapper = channelMapper;
        this.cardService = cardService;
        this.accountService = accountService;
        this.voucherService = voucherService;
        this.idempotency = idempotency;
        this.signService = signService;
        this.fix = fix;
    }

    /** 下单 */
    @Transactional
    public Map<String, Object> createOrder(String cardNo, Long amountCent, String channelCode) {
        if (amountCent == null) {
            throw new BizException(400, "金额不能为空");
        }
        // ---- V2 金额校验：vuln 只判非空，fixed 校验正数与上限 ----
        if (fix.on("V2")) {
            if (amountCent <= 0) {
                throw new BizException(400, "金额必须大于 0");
            }
            if (amountCent > MAX_SINGLE_CENT) {
                throw new BizException(400, "单笔充值不得超过 50,000 分（500 元）");
            }
        }

        CardAccount card = cardService.requireOwned(cardNo);
        if (!"ACTIVE".equals(card.getStatus())) {
            throw new BizException(409, "卡状态不可充值：" + card.getStatus());
        }

        String code = channelCode == null || channelCode.isBlank() ? "WECHAT" : channelCode.trim();
        PayChannel channel = channelMapper.selectOne(new LambdaQueryWrapper<PayChannel>()
                .eq(PayChannel::getChannelCode, code));
        if (channel == null || !"ACTIVE".equals(channel.getStatus())) {
            throw new BizException(400, "渠道不可用：" + code);
        }

        String rechargeNo = BizNo.recharge();
        RechargeOrder order = new RechargeOrder();
        order.setRechargeNo(rechargeNo);
        order.setUserId(AuthContext.requireUserId());
        order.setCardNo(card.getCardNo());
        order.setAmountCent(amountCent);
        order.setChannelCode(code);
        order.setStatus("CREATED");
        order.setPayUrl("http://pay-gateway.local/mock?rechargeNo=" + rechargeNo);
        order.setExpireAt(LocalDateTime.now().plusMinutes(15));
        order.setCreatedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.insert(order);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("rechargeNo", rechargeNo);
        res.put("amountCent", amountCent);
        res.put("amountYuan", String.format("%.2f", amountCent / 100.0));
        res.put("payUrl", order.getPayUrl());
        res.put("expireAt", order.getExpireAt().toString());
        return res;
    }

    public record ChannelNotify(String rechargeNo, String channelTxnNo, Long amountCent,
                                String status, String channelCode) {
    }

    /** 渠道回调：验签 -> 防重放 -> 幂等 -> 金额取值 -> 入账 -> 记账 */
    @Transactional
    public Map<String, Object> notify(ChannelNotify req, String signHeader) {
        if (req == null || req.rechargeNo() == null) {
            throw new BizException(400, "回调报文缺少 rechargeNo");
        }
        RechargeOrder order = orderMapper.selectOne(new LambdaQueryWrapper<RechargeOrder>()
                .eq(RechargeOrder::getRechargeNo, req.rechargeNo()));
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        String channelCode = req.channelCode() == null || req.channelCode().isBlank()
                ? order.getChannelCode() : req.channelCode();
        long notifyAmount = req.amountCent() == null ? 0L : req.amountCent();
        String status = req.status() == null ? "SUCCESS" : req.status();

        // ---- V5 验签 ----
        String canonical = String.join("|", channelCode, req.rechargeNo(),
                req.channelTxnNo() == null ? "" : req.channelTxnNo(),
                String.valueOf(notifyAmount), status);
        signService.verifyChannel(channelCode, signHeader, canonical, "V5");

        if (!"SUCCESS".equalsIgnoreCase(status)) {
            return Map.of("rechargeNo", order.getRechargeNo(), "result", "IGNORED",
                    "message", "非成功状态回调，已忽略");
        }

        // ---- V3 重放防护 + 幂等 ----
        if (fix.on("V3")) {
            String bizNo = req.channelTxnNo() == null ? order.getRechargeNo() : req.channelTxnNo();
            var reservation = idempotency.begin("RECHARGE_NOTIFY", bizNo, canonical);
            if (!reservation.firstTime()) {
                // 同一 channelTxnNo 重复回调：返回首次结果，不重复入账
                return Map.of("rechargeNo", order.getRechargeNo(), "result", "DUPLICATE",
                        "message", "重复回调，已幂等返回");
            }
        }

        // ---- V1 入账金额取值 ----
        long creditCent;
        if (fix.on("V1")) {
            // 修复：以订单金额为准，报文金额必须一致
            if (notifyAmount != order.getAmountCent()) {
                throw new BizException(409, "回调金额与订单金额不一致");
            }
            creditCent = order.getAmountCent();
        } else {
            // 漏洞：报文写多少就记多少
            creditCent = notifyAmount;
        }

        // ---- 订单状态 ----
        if ("PAID".equals(order.getStatus()) && fix.on("V3")) {
            return Map.of("rechargeNo", order.getRechargeNo(), "result", "DUPLICATE",
                    "message", "订单已支付，幂等返回");
        }

        // ---- 入账 + 记账 ----
        accountService.credit(order.getCardNo(), creditCent, "RECHARGE", order.getRechargeNo(),
                null, null, null, "渠道充值 " + channelCode);
        voucherService.recharge(order.getCardNo(), creditCent, order.getRechargeNo());

        // ---- 更新订单 ----
        RechargeOrder update = new RechargeOrder();
        update.setId(order.getId());
        update.setStatus("PAID");
        update.setPaidAt(LocalDateTime.now());
        update.setUpdatedAt(LocalDateTime.now());
        if (fix.on("V3")) {
            // 修复版写渠道流水号，靠唯一索引兜底；漏洞版不写，于是可被重放
            update.setChannelTxnNo(req.channelTxnNo());
        }
        try {
            orderMapper.updateById(update);
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "该渠道流水号已被其他订单占用");
        }

        if (fix.on("V3")) {
            String bizNo = req.channelTxnNo() == null ? order.getRechargeNo() : req.channelTxnNo();
            idempotency.complete("RECHARGE_NOTIFY", bizNo,
                    "{\"rechargeNo\":\"" + order.getRechargeNo() + "\",\"result\":\"SUCCESS\"}");
        }

        return Map.of("rechargeNo", order.getRechargeNo(), "result", "SUCCESS",
                "creditedCent", creditCent);
    }
}