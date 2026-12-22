-- 重算流水余额字段：使序列首尾衔接，末条 balance_after = card_account.balance_cent
-- 原理：期初 = 卡余额 - 流水净额；逐行累加
UPDATE __DB__.card_transaction t
JOIN (
    SELECT x.id,
           acc.balance_cent - fw.net_cent + IFNULL(x.run_sum, 0) AS before_cent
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
    JOIN (
        SELECT card_no,
               SUM(CASE WHEN txn_type = 'CONSUME' THEN -amount_cent ELSE amount_cent END) AS net_cent
        FROM __DB__.card_transaction
        GROUP BY card_no
    ) fw ON fw.card_no = x.card_no
    JOIN __DB__.card_account acc ON acc.card_no = x.card_no
) s ON s.id = t.id
SET t.balance_before_cent = s.before_cent,
    t.balance_after_cent  = s.before_cent
                          + CASE WHEN t.txn_type = 'CONSUME' THEN -t.amount_cent ELSE t.amount_cent END;