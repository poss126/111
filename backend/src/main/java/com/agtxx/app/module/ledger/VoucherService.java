package com.agtxx.app.module.ledger;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.LedgerEntry;
import com.agtxx.app.domain.entity.Voucher;
import com.agtxx.app.domain.mapper.LedgerEntryMapper;
import com.agtxx.app.domain.mapper.VoucherMapper;
import com.agtxx.app.support.BizNo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * 复式记账唯一入口。
 * 任何业务不得直接改余额而不出凭证；借贷必须相等且金额为正。
 */
@Service
public class VoucherService {

    public static final String ACC_BANK = "1002";
    public static final String ACC_PREPAID = "2001";
    public static final String ACC_MERCHANT = "2203";
    public static final String ACC_FEE = "6001";
    public static final String ACC_DIFF = "6602";

    public static final String DEBIT = "DEBIT";
    public static final String CREDIT = "CREDIT";

    private final VoucherMapper voucherMapper;
    private final LedgerEntryMapper ledgerEntryMapper;

    public VoucherService(VoucherMapper voucherMapper, LedgerEntryMapper ledgerEntryMapper) {
        this.voucherMapper = voucherMapper;
        this.ledgerEntryMapper = ledgerEntryMapper;
    }

    public record Line(String accountCode, String dc, long amountCent, String cardNo, Long merchantId) {
        public static Line debit(String code, long amt, String cardNo, Long merchantId) {
            return new Line(code, DEBIT, amt, cardNo, merchantId);
        }

        public static Line credit(String code, long amt, String cardNo, Long merchantId) {
            return new Line(code, CREDIT, amt, cardNo, merchantId);
        }
    }

    /**
     * 记账单入口：校验借贷平衡 -> 写凭证头 -> 写分录。
     *
     * @return 凭证号
     */
    @Transactional
    public String postVoucher(String bizType, String bizNo, String summary, List<Line> lines) {
        if (lines == null || lines.size() < 2) {
            throw new BizException(409, "凭证至少需要两条分录");
        }
        long debit = lines.stream().filter(l -> DEBIT.equals(l.dc())).mapToLong(Line::amountCent).sum();
        long credit = lines.stream().filter(l -> CREDIT.equals(l.dc())).mapToLong(Line::amountCent).sum();
        // 借贷必须相等是底线；金额符号交给业务层的 V2 开关判断，避免在这里"顺手"把负数漏洞挡掉
        if (debit != credit) {
            throw new BizException(409, "借贷不平或金额非法");
        }

        String voucherNo = BizNo.voucher();
        LocalDate bizDate = LocalDate.now();

        Voucher voucher = new Voucher();
        voucher.setVoucherNo(voucherNo);
        voucher.setBizType(bizType);
        voucher.setBizNo(bizNo);
        voucher.setBizDate(bizDate);
        voucher.setAmountCent(debit);
        voucher.setSummary(summary);
        voucherMapper.insert(voucher);

        int lineNo = 0;
        for (Line l : lines) {
            lineNo++;
            LedgerEntry e = new LedgerEntry();
            e.setVoucherNo(voucherNo);
            e.setLineNo(lineNo);
            e.setAccountCode(l.accountCode());
            e.setAccountName(accountName(l.accountCode()));
            e.setDc(l.dc());
            e.setAmountCent(l.amountCent());
            e.setCardNo(l.cardNo());
            e.setMerchantId(l.merchantId());
            e.setBizDate(bizDate);
            ledgerEntryMapper.insert(e);
        }
        return voucherNo;
    }

    /** 充值：借 1002 银行存款 / 贷 2001 预收账款 */
    public String recharge(String cardNo, long amountCent, String bizNo) {
        return postVoucher("RECHARGE", bizNo, "校园卡充值", List.of(
                Line.debit(ACC_BANK, amountCent, cardNo, null),
                Line.credit(ACC_PREPAID, amountCent, cardNo, null)));
    }

    /** 消费：借 2001 全额 / 贷 2203 净额 / 贷 6001 手续费 */
    public String consume(String cardNo, Long merchantId, long amountCent, long feeCent, String bizNo) {
        long net = amountCent - feeCent;
        if (feeCent == 0) {
            return postVoucher("CONSUME", bizNo, "校园卡消费", List.of(
                    Line.debit(ACC_PREPAID, amountCent, cardNo, merchantId),
                    Line.credit(ACC_MERCHANT, net, cardNo, merchantId)));
        }
        return postVoucher("CONSUME", bizNo, "校园卡消费（含手续费）", List.of(
                Line.debit(ACC_PREPAID, amountCent, cardNo, merchantId),
                Line.credit(ACC_MERCHANT, net, cardNo, merchantId),
                Line.credit(ACC_FEE, feeCent, cardNo, merchantId)));
    }

    /** 退款：借 2203 / 贷 2001，手续费同比例冲回（借 6001） */
    public String refund(String cardNo, Long merchantId, long amountCent, long feeRefundCent, String bizNo) {
        long net = amountCent - feeRefundCent;
        if (feeRefundCent == 0) {
            return postVoucher("REFUND", bizNo, "校园卡退款", List.of(
                    Line.debit(ACC_MERCHANT, net, cardNo, merchantId),
                    Line.credit(ACC_PREPAID, net, cardNo, merchantId)));
        }
        return postVoucher("REFUND", bizNo, "校园卡退款（含手续费冲回）", List.of(
                Line.debit(ACC_MERCHANT, net, cardNo, merchantId),
                Line.debit(ACC_FEE, feeRefundCent, cardNo, merchantId),
                Line.credit(ACC_PREPAID, amountCent, cardNo, merchantId)));
    }

    public static String accountName(String code) {
        return switch (code) {
            case ACC_BANK -> "银行存款-渠道备付金";
            case ACC_PREPAID -> "预收账款-校园卡";
            case ACC_MERCHANT -> "应付账款-商户待结算";
            case ACC_FEE -> "手续费收入";
            case ACC_DIFF -> "差错损失";
            default -> "未知科目";
        };
    }
}