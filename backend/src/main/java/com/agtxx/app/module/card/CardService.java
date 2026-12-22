package com.agtxx.app.module.card;

import com.agtxx.app.common.BizException;
import com.agtxx.app.domain.entity.CardAccount;
import com.agtxx.app.domain.entity.CardTransaction;
import com.agtxx.app.domain.mapper.CardAccountMapper;
import com.agtxx.app.domain.mapper.CardTransactionMapper;
import com.agtxx.app.security.AuthContext;
import com.agtxx.app.security.FixSwitch;
import com.agtxx.app.support.LuhnUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 卡账户：开户、绑卡、余额、流水 */
@Service
public class CardService {

    private static final int MAX_CARDS_PER_USER = 2;

    private final CardAccountMapper cardMapper;
    private final CardTransactionMapper txnMapper;
    private final FixSwitch fix;

    public CardService(CardAccountMapper cardMapper, CardTransactionMapper txnMapper, FixSwitch fix) {
        this.cardMapper = cardMapper;
        this.txnMapper = txnMapper;
        this.fix = fix;
    }

    public List<CardAccount> listMine() {
        Long userId = AuthContext.requireUserId();
        return cardMapper.selectList(new LambdaQueryWrapper<CardAccount>()
                .eq(CardAccount::getUserId, userId)
                .orderByAsc(CardAccount::getId));
    }

    /**
     * 取卡并校验归属：STUDENT/MERCHANT 只能访问本人的卡，ADMIN/FINANCE 可全局查看。
     *
     * V6（越权，CWE-639）：vuln 版直接返回卡对象，不做归属判定 —— 只要登录，改个 cardNo 就能看别人的余额和流水。
     * fixed 版才比对 userId。与"退款不校验归属""差错单关闭不校验角色"同属 V6 根因。
     */
    public CardAccount requireOwned(String cardNo) {
        CardAccount card = findByNo(cardNo);
        if (!fix.on("V6")) {
            return card;
        }
        AuthContext.CurrentUser user = AuthContext.current();
        if (user == null) {
            throw new BizException(401, "未登录");
        }
        Set<String> roles = user.roles() == null ? Set.of() : user.roles();
        boolean privileged = roles.contains("ADMIN") || roles.contains("FINANCE");
        if (!privileged && !user.userId().equals(card.getUserId())) {
            throw new BizException(403, "无权访问该卡");
        }
        return card;
    }

    public CardAccount findByNo(String cardNo) {
        if (cardNo == null || cardNo.isBlank()) {
            throw new BizException(400, "卡号不能为空");
        }
        CardAccount card = cardMapper.selectOne(new LambdaQueryWrapper<CardAccount>()
                .eq(CardAccount::getCardNo, cardNo.trim()));
        if (card == null) {
            throw new BizException(404, "卡不存在");
        }
        return card;
    }

    /** 开户：每人最多 2 张；未指定卡号则生成 Luhn 合法卡号 */
    @Transactional
    public CardAccount open(String requestedCardNo) {
        Long userId = AuthContext.requireUserId();
        AuthContext.CurrentUser user = AuthContext.current();

        long owned = cardMapper.selectCount(new LambdaQueryWrapper<CardAccount>()
                .eq(CardAccount::getUserId, userId));
        if (owned >= MAX_CARDS_PER_USER) {
            throw new BizException(409, "每人最多持有 " + MAX_CARDS_PER_USER + " 张卡");
        }

        String cardNo = requestedCardNo == null || requestedCardNo.isBlank()
                ? LuhnUtil.generate() : requestedCardNo.trim();
        if (!LuhnUtil.valid(cardNo)) {
            throw new BizException(400, "卡号校验失败（需 16 位且通过 Luhn）");
        }
        if (cardMapper.selectCount(new LambdaQueryWrapper<CardAccount>()
                .eq(CardAccount::getCardNo, cardNo)) > 0) {
            throw new BizException(409, "卡号已存在");
        }

        CardAccount card = new CardAccount();
        card.setCardNo(cardNo);
        card.setUserId(userId);
        card.setHolderUsername(user.username());
        card.setBalanceCent(0L);
        card.setOpeningBalanceCent(0L);
        card.setStatus("ACTIVE");
        card.setDailyLimitCent(500_000L);
        card.setCreatedAt(LocalDateTime.now());
        card.setUpdatedAt(LocalDateTime.now());
        cardMapper.insert(card);
        return card;
    }

    /** 挂失：本人操作，ACTIVE -> LOST */
    @Transactional
    public void reportLost(String cardNo) {
        CardAccount card = requireOwned(cardNo);
        if (!"ACTIVE".equals(card.getStatus())) {
            throw new BizException(409, "当前状态不可挂失：" + card.getStatus());
        }
        updateStatus(card, "LOST");
    }

    /** 冻结 / 解冻：仅 ADMIN */
    @Transactional
    public void freeze(String cardNo, boolean freeze) {
        CardAccount card = findByNo(cardNo);
        updateStatus(card, freeze ? "FROZEN" : "ACTIVE");
    }

    private void updateStatus(CardAccount card, String status) {
        CardAccount update = new CardAccount();
        update.setId(card.getId());
        update.setStatus(status);
        update.setUpdatedAt(LocalDateTime.now());
        cardMapper.updateById(update);
    }

    /** 流水分页：按 (createdAt, id) 稳定排序，翻页不重不漏 */
    public Page<CardTransaction> ledger(String cardNo, int page, int size) {
        CardAccount card = requireOwned(cardNo);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Page<CardTransaction> p = new Page<>(Math.max(page, 1), safeSize);
        return txnMapper.selectPage(p, new LambdaQueryWrapper<CardTransaction>()
                .eq(CardTransaction::getCardNo, card.getCardNo())
                .orderByAsc(CardTransaction::getCreatedAt)
                .orderByAsc(CardTransaction::getId));
    }
}