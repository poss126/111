package com.agtxx.app.module.trade;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.CardAccount;
import com.agtxx.app.domain.entity.CardTransaction;
import com.agtxx.app.domain.entity.Merchant;
import com.agtxx.app.domain.entity.PayOrder;
import com.agtxx.app.domain.entity.SysUser;
import com.agtxx.app.domain.entity.Terminal;
import com.agtxx.app.domain.mapper.CardTransactionMapper;
import com.agtxx.app.domain.mapper.MerchantMapper;
import com.agtxx.app.domain.mapper.PayOrderMapper;
import com.agtxx.app.domain.mapper.SysUserMapper;
import com.agtxx.app.domain.mapper.TerminalMapper;
import com.agtxx.app.module.ledger.VoucherService;
import com.agtxx.app.security.AuthContext;
import com.agtxx.app.security.FixSwitch;
import com.agtxx.app.support.BizNo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 消费：主扫（持卡人出码、商户扫）与被扫（商户建单、持卡人确认）。
 *
 * 漏洞分布：
 *  V1 金额篡改：vuln 直接采用报文 amountCent，不与商品价目/订单金额比对
 *  V2 负数溢出：vuln 只判 @NotNull，无符号/上限/日累计校验
 *  V4 并发双花：vuln 先查余额再覆盖更新
 *  V5 验签缺失：vuln 只判签名头非空
 */
@Service
public class PayService {

    /** 被扫免密额度：50 元 */
    private static final long NO_PASSWORD_CENT = 5_000L;
    /** 单笔消费上限（fixed）：200 元 */
    private static final long MAX_SINGLE_CENT = 20_000L;
    /** 未确认订单 120 秒关闭 */
    private static final long ORDER_TTL_SECONDS = 120L;

    private final PayOrderMapper orderMapper;
    private final MerchantMapper merchantMapper;
    private final TerminalMapper terminalMapper;
    private final SysUserMapper userMapper;
    private final CardTransactionMapper txnMapper;
    private final AccountService accountService;
    private final VoucherService voucherService;
    private final PayCodeStore payCodeStore;
    private final SignService signService;
    private final PasswordEncoder passwordEncoder;
    private final FixSwitch fix;

    public PayService(PayOrderMapper orderMapper, MerchantMapper merchantMapper,
                      TerminalMapper terminalMapper, SysUserMapper userMapper,
                      CardTransactionMapper txnMapper, AccountService accountService,
                      VoucherService voucherService, PayCodeStore payCodeStore,
                      SignService signService, PasswordEncoder passwordEncoder, FixSwitch fix) {
        this.orderMapper = orderMapper;
        this.merchantMapper = merchantMapper;
        this.terminalMapper = terminalMapper;
        this.userMapper = userMapper;
        this.txnMapper = txnMapper;
        this.accountService = accountService;
        this.voucherService = voucherService;
        this.payCodeStore = payCodeStore;
        this.signService = signService;
        this.passwordEncoder = passwordEncoder;
        this.fix = fix;
    }

    /** 持卡人：生成动态付款码 */
    public Map<String, Object> issuePayCode(String cardNo) {
        CardAccount card = accountService.load(cardNo);
        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null || (!user.roles().contains("ADMIN") && !user.userId().equals(card.getUserId()))) {
            throw new BizException(403, "只能为本人的卡生成付款码");
        }
        if (!"ACTIVE".equals(card.getStatus())) {
            throw new BizException(409, "卡状态不可支付：" + card.getStatus());
        }
        String code = payCodeStore.issue(card.getCardNo());
        return Map.of("cardNo", card.getCardNo(), "payCode", code, "ttlSeconds", 60);
    }

    public record MainScanReq(String payCode, Long amountCent, String terminalNo, String orderNo) {
    }

    /**
     * 主扫：商户终端扫描持卡人付款码扣款。
     */
    @Transactional
    public Map<String, Object> mainScan(MainScanReq req, String signHeader) {
        if (req == null || req.payCode() == null || req.payCode().isBlank()) {
            throw new BizException(400, "付款码不能为空");
        }
        if (req.amountCent() == null) {
            throw new BizException(400, "金额不能为空");
        }
        long amount = req.amountCent();

        // ---- V2 金额校验 ----
        if (fix.on("V2")) {
            if (amount <= 0) {
                throw new BizException(400, "金额必须大于 0");
            }
            if (amount > MAX_SINGLE_CENT) {
                throw new BizException(400, "单笔消费不得超过 200 元");
            }
        }

        // 付款码 -> 卡号（一次性）
        String cardNo;
        try {
            cardNo = payCodeStore.consume(req.payCode());
        } catch (IllegalStateException e) {
            throw new BizException(409, e.getMessage());
        }

        CardAccount card = accountService.load(cardNo);
        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null) {
            throw new BizException(401, "未登录");
        }

        // 商户归属：MERCHANT 角色只能用自己的终
        Merchant merchant = resolveMerchant(req.terminalNo(), user);

        // ---- V5 终端验签 ----
        String orderNo = req.orderNo() == null || req.orderNo().isBlank() ? BizNo.order() : req.orderNo();
        String canonical = String.join("|", String.valueOf(merchant.getId()),
                req.terminalNo() == null ? "" : req.terminalNo(),
                orderNo, String.valueOf(amount));
        Terminal terminal = findTerminal(req.terminalNo());
        signService.verifyTerminal(terminal == null ? -1L : terminal.getId(),
                req.terminalNo() == null ? "" : req.terminalNo(), signHeader, canonical, "V5");

        // ---- 日累计限额（fixed） ----
        if (fix.on("V2")) {
            long today = sumTodayConsume(cardNo);
            if (today + amount > card.getDailyLimitCent()) {
                throw new BizException(400, "超出日累计消费限额");
            }
        }

        // ---- V4 扣款 ----
        CardTransaction txn;
        if (fix.on("V4")) {
            txn = accountService.debitAtomic(cardNo, amount, "CONSUME", orderNo,
                    merchant.getId(), terminal == null ? null : terminal.getId(), "主扫消费");
        } else {
            txn = accountService.debitNaive(cardNo, amount, "CONSUME", orderNo,
                    merchant.getId(), terminal == null ? null : terminal.getId(), "主扫消费");
        }

        long fee = calcFee(amount, merchant.getFeeRateBp());
        PayOrder order = new PayOrder();
        order.setOrderNo(orderNo);
        order.setCardNo(cardNo);
        order.setMerchantId(merchant.getId());
        order.setTerminalId(terminal == null ? null : terminal.getId());
        order.setAmountCent(amount);
        order.setFeeCent(fee);
        order.setNetCent(amount - fee);
        order.setScanType("MAIN_SCAN");
        order.setStatus("PAID");
        order.setRefundedCent(0L);
        order.setPaidAt(LocalDateTime.now());
        order.setCreatedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.insert(order);

        voucherService.consume(cardNo, merchant.getId(), amount, fee, orderNo);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("orderNo", orderNo);
        res.put("cardNo", cardNo);
        res.put("amountCent", amount);
        res.put("feeCent", fee);
        res.put("netCent", amount - fee);
        res.put("status", "PAID");
        res.put("balanceAfterCent", txn.getBalanceAfterCent());
        return res;
    }

    public record CreateOrderReq(String cardNo, Long amountCent, String terminalNo) {
    }

    /** 被扫第一步：商户建单 */
    @Transactional
    public Map<String, Object> createOrder(CreateOrderReq req) {
        if (req == null || req.cardNo() == null) {
            throw new BizException(400, "卡号不能为空");
        }
        if (req.amountCent() == null) {
            throw new BizException(400, "金额不能为空");
        }
        long amount = req.amountCent();
        if (fix.on("V2")) {
            if (amount <= 0) {
                throw new BizException(400, "金额必须大于 0");
            }
            if (amount > MAX_SINGLE_CENT) {
                throw new BizException(400, "单笔消费不得超过 200 元");
            }
        }
        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        Merchant merchant = resolveMerchant(req.terminalNo(), user);
        Terminal terminal = findTerminal(req.terminalNo());

        String orderNo = BizNo.order();
        PayOrder order = new PayOrder();
        order.setOrderNo(orderNo);
        order.setCardNo(req.cardNo());
        order.setMerchantId(merchant.getId());
        order.setTerminalId(terminal == null ? null : terminal.getId());
        order.setAmountCent(amount);
        order.setFeeCent(0L);
        order.setNetCent(amount);
        order.setScanType("REVERSE_SCAN");
        order.setStatus("CREATED");
        order.setRefundedCent(0L);
        order.setExpireAt(LocalDateTime.now().plusSeconds(ORDER_TTL_SECONDS));
        order.setCreatedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.insert(order);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("orderNo", orderNo);
        res.put("amountCent", amount);
        res.put("needPassword", amount > NO_PASSWORD_CENT);
        res.put("expireAt", order.getExpireAt().toString());
        return res;
    }

    public record ConfirmReq(String orderNo, String payPassword) {
    }

    /** 被扫第二步：持卡人确认（≤50 元免密，>50 元需支付密码；重复确认幂等） */
    @Transactional
    public Map<String, Object> confirm(ConfirmReq req) {
        if (req == null || req.orderNo() == null) {
            throw new BizException(400, "订单号不能为空");
        }
        PayOrder order = orderMapper.selectOne(new LambdaQueryWrapper<PayOrder>()
                .eq(PayOrder::getOrderNo, req.orderNo()));
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }

        // 幂等：已支付直接返回同一结果
        if ("PAID".equals(order.getStatus())) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("orderNo", order.getOrderNo());
            res.put("status", "PAID");
            res.put("amountCent", order.getAmountCent());
            res.put("idempotent", true);
            return res;
        }
        if (!"CREATED".equals(order.getStatus())) {
            throw new BizException(409, "订单状态不可支付：" + order.getStatus());
        }
        if (order.getExpireAt() != null && order.getExpireAt().isBefore(LocalDateTime.now())) {
            closeExpired(order);
            throw new BizException(409, "订单已超时关闭（120 秒）");
        }

        // 归属：只能确认本人的卡
        CardAccount card = accountService.load(order.getCardNo());
        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        if (!user.roles().contains("ADMIN") && !user.userId().equals(card.getUserId())) {
            throw new BizException(403, "只能确认本人的订单");
        }

        // 支付密码
        if (order.getAmountCent() > NO_PASSWORD_CENT) {
            SysUser u = userMapper.selectById(card.getUserId());
            if (u == null || u.getPayPasswordHash() == null || u.getPayPasswordHash().isBlank()) {
                throw new BizException(400, "超过 50 元需支付密码，请先设置支付密码");
            }
            if (req.payPassword() == null || req.payPassword().isBlank()
                    || !passwordEncoder.matches(req.payPassword(), u.getPayPasswordHash())) {
                throw new BizException(401, "支付密码错误");
            }
        }

        Merchant merchant = merchantMapper.selectById(order.getMerchantId());
        long fee = calcFee(order.getAmountCent(), merchant == null ? 60 : merchant.getFeeRateBp());

        CardTransaction txn;
        if (fix.on("V4")) {
            txn = accountService.debitAtomic(order.getCardNo(), order.getAmountCent(), "CONSUME",
                    order.getOrderNo(), order.getMerchantId(), order.getTerminalId(), "被扫消费");
        } else {
            txn = accountService.debitNaive(order.getCardNo(), order.getAmountCent(), "CONSUME",
                    order.getOrderNo(), order.getMerchantId(), order.getTerminalId(), "被扫消费");
        }

        PayOrder update = new PayOrder();
        update.setId(order.getId());
        update.setStatus("PAID");
        update.setFeeCent(fee);
        update.setNetCent(order.getAmountCent() - fee);
        update.setPaidAt(LocalDateTime.now());
        update.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(update);

        voucherService.consume(order.getCardNo(), order.getMerchantId(), order.getAmountCent(), fee,
                order.getOrderNo());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("orderNo", order.getOrderNo());
        res.put("status", "PAID");
        res.put("amountCent", order.getAmountCent());
        res.put("feeCent", fee);
        res.put("balanceAfterCent", txn.getBalanceAfterCent());
        res.put("idempotent", false);
        return res;
    }

    private void closeExpired(PayOrder order) {
        PayOrder update = new PayOrder();
        update.setId(order.getId());
        update.setStatus("CLOSED");
        update.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(update);
    }

    private Merchant resolveMerchant(String terminalNo, AuthContext.CurrentUser user) {
        Terminal terminal = findTerminal(terminalNo);
        if (terminal != null) {
            Merchant m = merchantMapper.selectById(terminal.getMerchantId());
            if (m == null) {
                throw new BizException(404, "终端未绑定有效商户");
            }
            if ("REVOKED".equals(terminal.getStatus())) {
                throw new BizException(403, "终端已吊销");
            }
            return m;
        }
        // 未指定终端时，按当前用户绑定的商户账号兜底（演示便利）
        throw new BizException(400, "必须指定已登记的终端号 terminalNo");
    }

    private Terminal findTerminal(String terminalNo) {
        if (terminalNo == null || terminalNo.isBlank()) {
            return null;
        }
        return terminalMapper.selectOne(new LambdaQueryWrapper<Terminal>()
                .eq(Terminal::getTerminalNo, terminalNo.trim()));
    }

    private long sumTodayConsume(String cardNo) {
        QueryWrapper<CardTransaction> qw = new QueryWrapper<>();
        qw.select("COALESCE(SUM(amount_cent),0) AS s")
                .eq("card_no", cardNo)
                .eq("txn_type", "CONSUME")
                .eq("biz_date", LocalDate.now());
        Map<String, Object> row = txnMapper.selectMaps(qw).stream().findFirst().orElse(null);
        if (row == null || row.get("s") == null) {
            return 0L;
        }
        return ((Number) row.get("s")).longValue();
    }

    public static long calcFee(long amountCent, Integer feeRateBp) {
        int bp = feeRateBp == null ? 60 : feeRateBp;
        return Math.round(amountCent * bp / 10000.0);
    }
}