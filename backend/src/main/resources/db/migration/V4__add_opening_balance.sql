-- ============================================================================
-- S2 增量：卡账户增加期初余额字段
-- 用途：使 P0-5 的账务恒等式严格成立
--       期初余额 + Σ(收入 - 支出) == 当前余额
-- 数值由 scripts/seed/02-rebuild-balance.sql 回填（= 当前余额 - 流水净额）
-- ============================================================================
ALTER TABLE card_account
    ADD COLUMN opening_balance_cent BIGINT NOT NULL DEFAULT 0
        COMMENT '期初余额（分），账期开始前的结转余额' AFTER balance_cent;