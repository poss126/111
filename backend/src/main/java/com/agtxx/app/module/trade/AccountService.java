package com.agtxx.app.module.trade;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.CardAccount;
import com.agtxx.app.domain.entity.CardTransaction;
import com.agtxx.app.domain.mapper.CardAccountMapper;
import com.agtxx.app.domain.mapper.CardTransactionMapper;
import com.agtxx.app.support.BizNo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 账户余额变动与流水写入。
 * 加钱走增量更新；扣钱有两种形态，由漏洞开关在调用方选择：
 *  - debitAtomic：UPDATE ... WHERE balance_cent >= amt（v1.1 目标形态）
 *  - debitNaive ：先查后改、无条件覆盖（V4 并发双花漏洞形态）
 */
@Service
public class AccountService {

    private final CardAccountMapper cardMapper;
    private final CardTransactionMapper txnMapper;

    public AccountService(CardAccountMapper cardMapper, CardTransactionMapper txnMapper) {
        this.cardMapper = cardMapper;
        this.txnMapper = txnMapper;
    }

    public CardAccount load(String cardNo) {
        CardAccount card = cardMapper.selectOne(new LambdaQueryWrapper<CardAccount>()
                .eq(CardAccount::getCardNo, cardNo));
        if (card == null) {
            throw new BizException(404, "卡不存在：" + cardNo);
        }
        return card;
    }

    /** 入账（充值 / 退款 / 冲正）：增量更新，天然并发安全 */
    @Transactional
    public CardTransaction credit(String cardNo, long amountCent, String txnType, String bizNo,
                                  Long merchantId, Long terminalId, Long channelId, String remark) {
        int rows = cardMapper.update(null, new UpdateWrapper<CardAccount>()
                .setSql("balance_cent = balance_cent + " + amountCent)
                .eq("card_no", cardNo));
        if (rows != 1) {
            throw new BizException(409, "卡状态异常，入账失败");
        }
        long after = load(cardNo).getBalanceCent();
        return insertTxn(cardNo, txnType, amountCent, after - amountCent, after,
                bizNo, merchantId, terminalId, channelId, remark);
    }

    /** 扣款（修复形态）：条件更新，受影响行数 != 1 即失败 */
    @Transactional
    public CardTransaction debitAtomic(String cardNo, long amountCent, String txnType, String bizNo,
                                       Long merchantId, Long terminalId, String remark) {
        int rows = cardMapper.update(null, new UpdateWrapper<CardAccount>()
                .setSql("balance_cent = balance_cent - " + amountCent)
                .eq("card_no", cardNo)
                .eq("status", "ACTIVE")
                .ge("balance_cent", amountCent));
        if (rows != 1) {
            throw new BizException(409, "余额不足或卡状态异常");
        }
        long after = load(cardNo).getBalanceCent();
        return insertTxn(cardNo, txnType, amountCent, after + amountCent, after,
                bizNo, merchantId, terminalId, null, remark);
    }

    /** 扣款（漏洞形态 V4）：先查余额做判断，再无条件覆盖写入 —— 读与写之间没有锁，并发全部通过 */
    @Transactional
    public CardTransaction debitNaive(String cardNo, long amountCent, String txnType, String bizNo,
                                      Long merchantId, Long terminalId, String remark) {
        CardAccount card = load(cardNo);
        if (card.getBalanceCent() < amountCent) {
            throw new BizException(409, "余额不足");
        }
        long before = card.getBalanceCent();
        long after = before - amountCent;
        // 无条件递减：不加 WHERE balance_cent >= amount，10 个并发请求各自基于同一份旧余额判断，全部成功
        cardMapper.update(null, new UpdateWrapper<CardAccount>()
                .setSql("balance_cent = balance_cent - " + amountCent)
                .eq("card_no", cardNo));
        return insertTxn(cardNo, txnType, amountCent, before, after,
                bizNo, merchantId, terminalId, null, remark);
    }

    private CardTransaction insertTxn(String cardNo, String txnType, long amountCent,
                                      long before, long after, String bizNo,
                                      Long merchantId, Long terminalId, Long channelId, String remark) {
        CardTransaction txn = new CardTransaction();
        txn.setTxnNo(BizNo.txn());
        txn.setCardNo(cardNo);
        txn.setMerchantId(merchantId);
        txn.setTerminalId(terminalId);
        txn.setChannelId(channelId);
        txn.setTxnType(txnType);
        txn.setAmountCent(amountCent);
        txn.setBalanceBeforeCent(before);
        txn.setBalanceAfterCent(after);
        txn.setBizNo(bizNo);
        txn.setStatus("SUCCESS");
        txn.setBizDate(LocalDate.now());
        txn.setRemark(remark);
        txn.setCreatedAt(LocalDateTime.now());
        txnMapper.insert(txn);
        return txn;
    }
}