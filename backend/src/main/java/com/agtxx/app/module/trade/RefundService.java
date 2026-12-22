package com.agtxx.app.module.trade;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.CardAccount;
import com.agtxx.app.domain.entity.PayOrder;
import com.agtxx.app.domain.entity.RefundOrder;
import com.agtxx.app.domain.entity.SysUser;
import com.agtxx.app.domain.mapper.PayOrderMapper;
import com.agtxx.app.domain.mapper.RefundOrderMapper;
import com.agtxx.app.domain.mapper.SysUserMapper;
import com.agtxx.app.module.audit.AuditService;
import com.agtxx.app.module.ledger.VoucherService;
import com.agtxx.app.security.AuthContext;
import com.agtxx.app.security.FixSwitch;
import com.agtxx.app.support.BizNo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 退款。
 *
 * V6 越权：vuln 只校验登录，不校验原单归属与累计可退额；
 *          fixed 校验归属（本人 / 本商户 / 财务）+ 累计退款不超原单 + 7 日时限 + 状态机。
 */
@Service
public class RefundService {

    private static final long REFUND_WINDOW_DAYS = 7;

    private final PayOrderMapper orderMapper;
    private final RefundOrderMapper refundMapper;
    private final SysUserMapper userMapper;
    private final AccountService accountService;
    private final VoucherService voucherService;
    private final AuditService auditService;
    private final FixSwitch fix;

    public RefundService(PayOrderMapper orderMapper, RefundOrderMapper refundMapper,
                         SysUserMapper userMapper, AccountService accountService,
                         VoucherService voucherService, AuditService auditService, FixSwitch fix) {
        this.orderMapper = orderMapper;
        this.refundMapper = refundMapper;
        this.userMapper = userMapper;
        this.accountService = accountService;
        this.voucherService = voucherService;
        this.auditService = auditService;
        this.fix = fix;
    }

    public record RefundReq(String orderNo, Long amountCent, String reason) {
    }

    @Transactional
    public Map<String, Object> refund(RefundReq req) {
        if (req == null || req.orderNo() == null || req.orderNo().isBlank()) {
            throw new BizException(400, "订单号不能为空");
        }
        if (req.amountCent() == null) {
            throw new BizException(400, "退款金额不能为空");
        }
        PayOrder order = orderMapper.selectOne(new LambdaQueryWrapper<PayOrder>()
                .eq(PayOrder::getOrderNo, req.orderNo()));
        if (order == null) {
            throw new BizException(404, "原订单不存在");
        }

        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        Set<String> roles = user.roles() == null ? Set.of() : user.roles();
        long amount = req.amountCent();

        // ================= V6：归属与额度校验 =================
        if (fix.on("V6")) {
            if (amount <= 0) {
                throw new BizException(400, "退款金额必须大于 0");
            }
            // 状态必须可退
            if (!Set.of("PAID", "PARTIAL_REFUNDED").contains(order.getStatus())) {
                throw new BizException(409, "订单状态不可退款：" + order.getStatus());
            }
            // 7 日时限
            if (order.getPaidAt() != null
                    && order.getPaidAt().isBefore(LocalDateTime.now().minusDays(REFUND_WINDOW_DAYS))) {
                throw new BizException(409, "超过 7 日退款时限");
            }
            // 累计退款不超原单
            long refunded = order.getRefundedCent() == null ? 0L : order.getRefundedCent();
            if (refunded + amount > order.getAmountCent()) {
                throw new BizException(409, "累计退款额超过原单金额（已退 " + refunded
                        + " 分，本次 " + amount + " 分，原单 " + order.getAmountCent() + " 分）");
            }
            // 归属：本人 / 本商户 / 财务与管理
            boolean financeOrAdmin = roles.contains("FINANCE") || roles.contains("ADMIN");
            if (!financeOrAdmin) {
                CardAccount card = accountService.load(order.getCardNo());
                boolean isOwner = user.userId().equals(card.getUserId());
                boolean isMerchant = roles.contains("MERCHANT")
                        && order.getMerchantId() != null
                        && merchantIdOf(user) != null
                        && order.getMerchantId().equals(merchantIdOf(user));
                if (!isOwner && !isMerchant) {
                    throw new BizException(403, "无权对该订单退款");
                }
            }
        }

        // 手续费按比例冲回
        long feeRefund = order.getAmountCent() == 0 ? 0
                : Math.round((order.getFeeCent() == null ? 0 : order.getFeeCent())
                             * (double) amount / order.getAmountCent());

        RefundOrder refund = new RefundOrder();
        refund.setRefundNo(BizNo.refund());
        refund.setOrderNo(order.getOrderNo());
        refund.setCardNo(order.getCardNo());
        refund.setMerchantId(order.getMerchantId());
        refund.setAmountCent(amount);
        refund.setFeeRefundCent(feeRefund);
        refund.setReason(req.reason());
        refund.setStatus("SUCCESS");
        refund.setOperator(user.username());
        refund.setCreatedAt(LocalDateTime.now());
        refundMapper.insert(refund);

        // 回原卡
        accountService.credit(order.getCardNo(), amount, "REFUND", refund.getRefundNo(),
                order.getMerchantId(), order.getTerminalId(), null, "订单退款 " + order.getOrderNo());
        voucherService.refund(order.getCardNo(), order.getMerchantId(), amount, feeRefund,
                refund.getRefundNo());

        // 订单状态迁移
        long newRefunded = (order.getRefundedCent() == null ? 0L : order.getRefundedCent()) + amount;
        PayOrder update = new PayOrder();
        update.setId(order.getId());
        update.setRefundedCent(newRefunded);
        update.setStatus(newRefunded >= order.getAmountCent() ? "REFUNDED" : "PARTIAL_REFUNDED");
        update.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(update);

        auditService.record("REFUND", "ORDER", order.getOrderNo(),
                "退款 " + amount + " 分，手续费冲回 " + feeRefund + " 分");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("refundNo", refund.getRefundNo());
        res.put("orderNo", order.getOrderNo());
        res.put("amountCent", amount);
        res.put("feeRefundCent", feeRefund);
        res.put("orderStatus", update.getStatus());
        res.put("totalRefundedCent", newRefunded);
        return res;
    }

    /** 商户角色对应的商户 id（演示实现：按用户名匹配商户账号，实际应由账号-商户关联表提供） */
    private Long merchantIdOf(AuthContext.CurrentUser user) {
        SysUser u = userMapper.selectById(user.userId());
        if (u == null) {
            return null;
        }
        // 约定：商户账号 display_name 形如 "MERCHANT:12"，便于演示不引入新表
        String dn = u.getDisplayName();
        if (dn != null && dn.startsWith("MERCHANT:")) {
            try {
                return Long.valueOf(dn.substring("MERCHANT:".length()));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}