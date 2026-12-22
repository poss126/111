-- ============================================================================
-- 重算流水余额链 + 回填期初余额
-- 恒等式：opening_balance_cent + Σ(收入-支出) == balance_cent
--   1) 期初 = 当前余额 - 流水净额
--   2) 流水链从期初开始逐笔累加，末条 balance_after 必然等于当前余额
-- ============================================================================

-- ---------- 1. 回填期初余额 ----------
UPDATE __DB__.card_account c
JOIN (
    SELECT card_no,
           SUM(CASE WHEN txn_type = 'CONSUME' THEN -amount_cent ELSE amount_cent END) AS net_cent
    FROM __DB__.card_transaction
    GROUP BY card_no
) f ON f.card_no = c.card_no
SET c.opening_balance_cent = c.balance_cent - f.net_cent;

-- 无流水的卡，期初即等于当前余额
UPDATE __DB__.card_account c
SET c.opening_balance_cent = c.balance_cent
WHERE NOT EXISTS (
    SELECT 1 FROM __DB__.card_transaction t WHERE t.card_no = c.card_no
);

-- ---------- 2. 从期初开始重算流水链 ----------
UPDATE __DB__.card_transaction t
JOIN (
    SELECT x.id,
           acc.opening_balance_cent + IFNULL(x.run_sum, 0) AS before_cent
    FROM (
        SELECT id, card_no,
               SUM(signed_cent) OVER (
                   PARTITION BY card_no ORDER BY created_at, id
                   ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING
               ) AS run_sum
        FROM (
            SELECT id, card_no, created_at,
                   CASE WHEN txn_type = 'CONSUME' THEN -amount_cent ELSE amount_cent END AS signed_cent
            FROM __DB__.card_transaction
        ) a
    ) x
    JOIN __DB__.card_account acc ON acc.card_no = x.card_no
) s ON s.id = t.id
SET t.balance_before_cent = s.before_cent,
    t.balance_after_cent  = s.before_cent
                          + CASE WHEN t.txn_type = 'CONSUME' THEN -t.amount_cent ELSE t.amount_cent END;