package com.agtxx.app.module.trade;

import com.agtxx.app.common.Result;
import com.agtxx.app.module.card.CardService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class TradeController {

    private final RechargeService rechargeService;
    private final PayService payService;
    private final RefundService refundService;
    private final CardService cardService;

    public TradeController(RechargeService rechargeService, PayService payService,
                           RefundService refundService, CardService cardService) {
        this.rechargeService = rechargeService;
        this.payService = payService;
        this.refundService = refundService;
        this.cardService = cardService;
    }

    public record RechargeReq(String cardNo, Long amountCent, String channelCode) {
    }

    /** 充值下单：持卡人本人 */
    @PostMapping("/recharge/orders")
    @PreAuthorize("hasAnyRole('STUDENT','ADMIN')")
    public Result<Map<String, Object>> createRecharge(@RequestBody RechargeReq req) {
        cardService.requireOwned(req.cardNo());
        return Result.ok(rechargeService.createOrder(req.cardNo(), req.amountCent(), req.channelCode()));
    }

    /** 渠道回调：外部系统调用，不走 JWT，靠 X-Channel-Sign 验签 */
    @PostMapping("/channel/notify/recharge")
    public Result<Map<String, Object>> channelNotify(
            @RequestBody RechargeService.ChannelNotify notify,
            @RequestHeader(value = "X-Channel-Sign", required = false) String sign) {
        return Result.ok(rechargeService.notify(notify, sign));
    }

    /** 持卡人：生成 60 秒一次性付款码 */
    @GetMapping("/cards/{cardNo}/pay-code")
    public Result<Map<String, Object>> payCode(@PathVariable String cardNo) {
        return Result.ok(payService.issuePayCode(cardNo));
    }

    /** 商户：主扫扣款 */
    @PostMapping("/merchant/pay/main-scan")
    @PreAuthorize("hasAnyRole('MERCHANT','ADMIN')")
    public Result<Map<String, Object>> mainScan(
            @RequestBody PayService.MainScanReq req,
            @RequestHeader(value = "X-Term-Sign", required = false) String sign) {
        return Result.ok(payService.mainScan(req, sign));
    }

    /** 商户：被扫建单 */
    @PostMapping("/merchant/orders")
    @PreAuthorize("hasAnyRole('MERCHANT','ADMIN')")
    public Result<Map<String, Object>> createOrder(@RequestBody PayService.CreateOrderReq req) {
        return Result.ok(payService.createOrder(req));
    }

    /** 持卡人：确认被扫订单 */
    @PostMapping("/pay/confirm")
    @PreAuthorize("hasAnyRole('STUDENT','ADMIN')")
    public Result<Map<String, Object>> confirm(@RequestBody PayService.ConfirmReq req) {
        return Result.ok(payService.confirm(req));
    }

    /** 退款：四类角色均可申请，越权由服务层按归属判定 */
    @PostMapping("/refunds")
    @PreAuthorize("hasAnyRole('STUDENT','MERCHANT','FINANCE','ADMIN')")
    public Result<Map<String, Object>> refund(@RequestBody RefundService.RefundReq req) {
        return Result.ok(refundService.refund(req));
    }
}