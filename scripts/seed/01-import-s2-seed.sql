-- ============================================================================
-- S2 种子数据导入模板：s2_seed -> __DB__
-- 金额单位转换：DECIMAL(元) * 100 -> BIGINT(分)
-- 占位符 __DB__ 由导入脚本替换为 card_vuln / card_fixed
-- 可重复执行（先清空业务表，保留 demo 账号）
-- ============================================================================

-- ---------- 0. 清理（保留 demo 演示账号） ----------
DELETE FROM __DB__.card_transaction;
DELETE FROM __DB__.card_account;
DELETE FROM __DB__.pay_order;
DELETE FROM __DB__.refund_order;
DELETE FROM __DB__.recharge_order;
DELETE FROM __DB__.voucher;
DELETE FROM __DB__.ledger_entry;
DELETE FROM __DB__.idempotency_record;
DELETE FROM __DB__.recon_diff;
DELETE FROM __DB__.recon_batch;
DELETE FROM __DB__.audit_log;
DELETE FROM __DB__.terminal;
DELETE FROM __DB__.merchant;
DELETE FROM __DB__.signing_key;
DELETE FROM __DB__.pay_channel;
DELETE FROM __DB__.sys_user WHERE username <> 'demo';

-- demo 让出 id=1，给种子账号使用
UPDATE __DB__.sys_user SET id = 999999 WHERE username = 'demo';

-- ---------- 1. 用户（2125 个，口令 Test@123 的 BCrypt 哈希随种子带入） ----------
INSERT INTO __DB__.sys_user (id, username, password_hash, display_name, role, enabled, created_at)
SELECT id, username, password_hash, display_name, role, enabled, created_at
FROM s2_seed.sys_user;

-- ---------- 2. 卡账户（2000 张，余额 元 -> 分） ----------
INSERT INTO __DB__.card_account (id, card_no, user_id, holder_username, balance_cent, status, created_at, updated_at)
SELECT id, card_no, user_id, holder_username,
       ROUND(balance * 100) AS balance_cent,
       status, created_at, updated_at
FROM s2_seed.card;

-- ---------- 3. 商户（120 家，手续费默认 0.6% = 60bp） ----------
INSERT INTO __DB__.merchant (id, merchant_no, name, category, status, fee_rate_bp, created_at)
SELECT id, merchant_no, name, category, status, 60, created_at
FROM s2_seed.merchant;

-- ---------- 4. 终端（150 台） ----------
INSERT INTO __DB__.terminal (id, terminal_no, merchant_id, location, status,
                             current_key_version, key_rotated_at, fingerprint_sha256, note, created_at)
SELECT id, terminal_no, merchant_id, location, status,
       key_version, key_rotated_at, fingerprint_sha256, note, created_at
FROM s2_seed.terminal;

-- ---------- 5. 支付渠道（3 个） ----------
INSERT INTO __DB__.pay_channel (id, channel_code, name, status, created_at)
SELECT id, channel_code, name, status, created_at
FROM s2_seed.pay_channel;

-- ---------- 6. 终端密钥 v1（150 条；已轮换到 v2 的作 REVOKED） ----------
INSERT INTO __DB__.signing_key (owner_type, owner_id, key_version, api_key, secret_cipher,
                                status, effective_from, grace_until, created_at)
SELECT 'TERMINAL', id, 'v1', CONCAT('TK', LPAD(id, 4, '0'), '-V1'), api_key_v1,
       CASE WHEN status = 'ACTIVE' AND key_version = 1 THEN 'ACTIVE' ELSE 'REVOKED' END,
       created_at,
       CASE WHEN key_rotated_at IS NOT NULL THEN DATE_ADD(key_rotated_at, INTERVAL 24 HOUR) ELSE NULL END,
       created_at
FROM s2_seed.terminal
WHERE api_key_v1 IS NOT NULL AND api_key_v1 <> '';

-- ---------- 7. 终端密钥 v2（20 条，已轮换的终端） ----------
INSERT INTO __DB__.signing_key (owner_type, owner_id, key_version, api_key, secret_cipher,
                                status, effective_from, grace_until, created_at)
SELECT 'TERMINAL', id, 'v2', CONCAT('TK', LPAD(id, 4, '0'), '-V2'), api_key_v2,
       CASE WHEN status = 'ACTIVE' THEN 'ACTIVE' ELSE 'REVOKED' END,
       IFNULL(key_rotated_at, created_at),
       CASE WHEN key_rotated_at IS NOT NULL THEN DATE_ADD(key_rotated_at, INTERVAL 24 HOUR) ELSE NULL END,
       created_at
FROM s2_seed.terminal
WHERE api_key_v2 IS NOT NULL AND api_key_v2 <> '';

-- ---------- 8. 渠道密钥（3 渠道 x 2 版本 = 6 条） ----------
INSERT INTO __DB__.signing_key (owner_type, owner_id, key_version, api_key, secret_cipher,
                                status, effective_from, grace_until, created_at)
SELECT 'CHANNEL', channel_id, key_version, api_key, secret,
       status, effective_from, grace_until, effective_from
FROM s2_seed.channel_key;

-- ---------- 9. 卡流水（20 万条，金额 元 -> 分） ----------
INSERT INTO __DB__.card_transaction (id, txn_no, card_no, merchant_id, terminal_id, channel_id,
                                     txn_type, amount_cent, balance_before_cent, balance_after_cent,
                                     status, biz_date, created_at, remark)
SELECT id, txn_no, card_no, merchant_id, terminal_id, channel_id,
       type,
       ROUND(amount * 100),
       ROUND(balance_before * 100),
       ROUND(balance_after * 100),
       status, biz_date, created_at, remark
FROM s2_seed.card_transaction;