-- ============================================================================
-- S2 校园一卡通充值与消费平台 · 核心表结构
-- 规则（强制）：
--   1) 金额一律 BIGINT，单位"分"，禁止 DECIMAL / FLOAT / DOUBLE 存业务金额
--   2) 不在数据库层加 CHECK 约束（余额/金额合法性由业务层判定），
--      否则 V2（负数与溢出）漏洞无法复现
--   3) 密钥字段预留密文形态，v1.1 起改为密文存储，禁止明文入库
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. 用户（四类角色：STUDENT / MERCHANT / FINANCE / ADMIN）
--    脚手架演示表角色为逗号串，本题改为单值角色，故重建
-- ---------------------------------------------------------------------------
DROP TABLE IF EXISTS sys_user;
CREATE TABLE sys_user (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    username          VARCHAR(64)  NOT NULL,
    password_hash     VARCHAR(100) NOT NULL,
    display_name      VARCHAR(64)  NOT NULL DEFAULT '',
    role              VARCHAR(32)  NOT NULL COMMENT 'STUDENT/MERCHANT/FINANCE/ADMIN',
    pay_password_hash VARCHAR(100) NULL     COMMENT '支付密码，>50 元被扫需校验',
    pay_fail_count    INT          NOT NULL DEFAULT 0,
    locked_until      DATETIME     NULL     COMMENT '连续错 5 次锁卡',
    enabled           TINYINT(1)   NOT NULL DEFAULT 1,
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username),
    KEY idx_user_role (role)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '用户与角色';

-- 演示账号 demo/demo123（ADMIN），其余账号由种子导入脚本写入
INSERT INTO sys_user (id, username, password_hash, display_name, role, enabled)
VALUES (1, 'demo', '$2a$10$6njofn/88mUeYM8W8EBkE.d3ib.f65g7IPCGO43YIOMnhOmvYvzfa', '演示账号', 'ADMIN', 1);

-- ---------------------------------------------------------------------------
-- 2. 卡账户（余额以"分"存 BIGINT）
-- ---------------------------------------------------------------------------
CREATE TABLE card_account (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    card_no          VARCHAR(32) NOT NULL,
    user_id          BIGINT      NOT NULL,
    holder_username  VARCHAR(64) NOT NULL,
    balance_cent     BIGINT      NOT NULL DEFAULT 0 COMMENT '余额（分）',
    status           VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/FROZEN/LOST/CLOSED',
    daily_limit_cent BIGINT      NOT NULL DEFAULT 500000 COMMENT '日累计消费上限（分）',
    created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_card_no (card_no),
    KEY idx_card_user (user_id),
    KEY idx_card_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '校园卡账户';

-- ---------------------------------------------------------------------------
-- 3. 商户
-- ---------------------------------------------------------------------------
CREATE TABLE merchant (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    merchant_no  VARCHAR(32)  NOT NULL,
    name         VARCHAR(128) NOT NULL,
    category     VARCHAR(32)  NOT NULL COMMENT 'CANTEEN/SUPERMARKET/PRINT/OTHER',
    fee_rate_bp  INT          NOT NULL DEFAULT 60 COMMENT '手续费万分比，60 = 0.6%',
    status       VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/FROZEN/CLOSED',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merchant_no (merchant_no),
    KEY idx_merchant_cat (category),
    KEY idx_merchant_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '商户';

-- ---------------------------------------------------------------------------
-- 4. 终端（商户持有的收款设备）
-- ---------------------------------------------------------------------------
CREATE TABLE terminal (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    terminal_no        VARCHAR(32)  NOT NULL,
    merchant_id        BIGINT       NOT NULL,
    location           VARCHAR(128) NULL,
    status             VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/REVOKED/FAKE',
    current_key_version INT         NOT NULL DEFAULT 1 COMMENT '当前生效密钥版本',
    key_rotated_at     DATETIME     NULL,
    fingerprint_sha256 VARCHAR(64)  NULL COMMENT '设备指纹',
    note               VARCHAR(255) NULL,
    created_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_terminal_no (terminal_no),
    KEY idx_terminal_merchant (merchant_id),
    KEY idx_terminal_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '终端';

-- ---------------------------------------------------------------------------
-- 5. 签名密钥（终端与渠道共用，支持 v1→v2 双活轮换）
--    secret_cipher 预留密文形态；v1.0 为演示数据明文，v1.1 改为密文
-- ---------------------------------------------------------------------------
CREATE TABLE signing_key (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    owner_type     VARCHAR(16)  NOT NULL COMMENT 'TERMINAL/CHANNEL',
    owner_id       BIGINT       NOT NULL,
    key_version    VARCHAR(8)   NOT NULL COMMENT 'v1/v2',
    api_key        VARCHAR(128) NOT NULL DEFAULT '',
    secret_cipher  VARCHAR(512) NOT NULL COMMENT 'HMAC 密钥，密文存储',
    status         VARCHAR(16)  NOT NULL COMMENT 'ACTIVE/GRACE/REVOKED',
    effective_from DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    grace_until    DATETIME     NULL COMMENT '旧版本双活截止时间',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_signing_owner_ver (owner_type, owner_id, key_version),
    KEY idx_signing_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '终端/渠道签名密钥（旧版本双活 24h）';

-- ---------------------------------------------------------------------------
-- 6. 支付渠道（微信/支付宝/银联，本地模拟）
-- ---------------------------------------------------------------------------
CREATE TABLE pay_channel (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    channel_code VARCHAR(32) NOT NULL COMMENT 'WECHAT/ALIPAY/UNIONPAY',
    name         VARCHAR(64) NOT NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_channel_code (channel_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '支付渠道';

-- ---------------------------------------------------------------------------
-- 7. 充值订单
-- ---------------------------------------------------------------------------
CREATE TABLE recharge_order (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    recharge_no     VARCHAR(48) NOT NULL,
    user_id         BIGINT      NOT NULL,
    card_no         VARCHAR(32) NOT NULL,
    amount_cent     BIGINT      NOT NULL COMMENT '下单金额（分）',
    channel_code    VARCHAR(32) NOT NULL,
    channel_txn_no  VARCHAR(64) NULL COMMENT '渠道流水号，回调幂等键',
    status          VARCHAR(16) NOT NULL DEFAULT 'CREATED'
                    COMMENT 'CREATED/PAID/CLOSED/REVERSED',
    pay_url         VARCHAR(255) NULL,
    paid_at         DATETIME    NULL,
    expire_at       DATETIME    NULL,
    created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_recharge_no (recharge_no),
    UNIQUE KEY uk_recharge_channel_txn (channel_txn_no),
    KEY idx_recharge_user (user_id),
    KEY idx_recharge_card (card_no),
    KEY idx_recharge_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '充值订单';

-- ---------------------------------------------------------------------------
-- 8. 消费订单（主扫 MAIN_SCAN / 被扫 REVERSE_SCAN）
-- ---------------------------------------------------------------------------
CREATE TABLE pay_order (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    order_no      VARCHAR(48) NOT NULL,
    card_no       VARCHAR(32) NOT NULL,
    merchant_id   BIGINT      NOT NULL,
    terminal_id   BIGINT      NULL,
    amount_cent   BIGINT      NOT NULL COMMENT '交易金额（分）',
    fee_cent      BIGINT      NOT NULL DEFAULT 0 COMMENT '手续费（分），0.6%',
    net_cent      BIGINT      NOT NULL DEFAULT 0 COMMENT '商户净额（分）',
    scan_type     VARCHAR(16) NOT NULL COMMENT 'MAIN_SCAN/REVERSE_SCAN',
    pay_code      VARCHAR(64) NULL COMMENT '动态付款码，60 秒一次性',
    status        VARCHAR(32) NOT NULL DEFAULT 'CREATED'
                  COMMENT 'CREATED/PAID/CLOSED/REFUNDING/PARTIAL_REFUNDED/REFUNDED',
    refunded_cent BIGINT      NOT NULL DEFAULT 0 COMMENT '累计已退（分）',
    paid_at       DATETIME    NULL,
    expire_at     DATETIME    NULL,
    created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    UNIQUE KEY uk_pay_code (pay_code),
    KEY idx_order_card (card_no),
    KEY idx_order_merchant (merchant_id),
    KEY idx_order_status (status),
    KEY idx_order_paid_at (paid_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '消费订单';

-- ---------------------------------------------------------------------------
-- 9. 退款单
-- ---------------------------------------------------------------------------
CREATE TABLE refund_order (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    refund_no       VARCHAR(48) NOT NULL,
    order_no        VARCHAR(48) NOT NULL COMMENT '原消费订单号',
    card_no         VARCHAR(32) NOT NULL,
    merchant_id     BIGINT      NOT NULL,
    amount_cent     BIGINT      NOT NULL COMMENT '退款金额（分）',
    fee_refund_cent BIGINT      NOT NULL DEFAULT 0 COMMENT '按比例冲回的手续费（分）',
    reason          VARCHAR(255) NULL,
    status          VARCHAR(16) NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED',
    operator        VARCHAR(64) NULL,
    created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_refund_order (order_no),
    KEY idx_refund_card (card_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '退款单';

-- ---------------------------------------------------------------------------
-- 10. 卡账户流水（持卡人可见的交易明细）
-- ---------------------------------------------------------------------------
CREATE TABLE card_transaction (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    txn_no             VARCHAR(48)  NOT NULL,
    card_no            VARCHAR(32)  NOT NULL,
    merchant_id        BIGINT       NULL,
    terminal_id        BIGINT       NULL,
    channel_id         BIGINT       NULL,
    txn_type           VARCHAR(16)  NOT NULL COMMENT 'RECHARGE/CONSUME/REFUND/REVERSAL',
    amount_cent        BIGINT       NOT NULL COMMENT '发生额（分），正数',
    balance_before_cent BIGINT      NOT NULL,
    balance_after_cent  BIGINT      NOT NULL,
    biz_no             VARCHAR(48)  NULL COMMENT '关联订单号',
    status             VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS',
    biz_date           DATE         NOT NULL,
    remark             VARCHAR(128) NULL,
    created_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_txn_no (txn_no),
    KEY idx_txn_card_time (card_no, created_at, id),
    KEY idx_txn_bizdate (biz_date),
    KEY idx_txn_type (txn_type)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '卡账户流水（翻页按 created_at,id 稳定排序）';

-- ---------------------------------------------------------------------------
-- 11. 会计凭证（一借一贷或多行分录的头部）
-- ---------------------------------------------------------------------------
CREATE TABLE voucher (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    voucher_no  VARCHAR(48) NOT NULL,
    biz_type    VARCHAR(16) NOT NULL COMMENT 'RECHARGE/CONSUME/REFUND/SETTLE/DIFF',
    biz_no      VARCHAR(48) NOT NULL COMMENT '业务单号',
    biz_date    DATE        NOT NULL,
    amount_cent BIGINT      NOT NULL COMMENT '凭证金额（分），借贷合计',
    summary     VARCHAR(128) NULL,
    created_by  VARCHAR(64)  NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_voucher_no (voucher_no),
    KEY idx_voucher_biz (biz_type, biz_no),
    KEY idx_voucher_date (biz_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '会计凭证（唯一入口 postVoucher 写入）';

-- ---------------------------------------------------------------------------
-- 12. 会计分录（借贷明细，Σ借 == Σ贷 由 postVoucher 校验）
-- ---------------------------------------------------------------------------
CREATE TABLE ledger_entry (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    voucher_no   VARCHAR(48) NOT NULL,
    line_no      INT         NOT NULL COMMENT '凭证内行号，从 1 开始',
    account_code VARCHAR(8)  NOT NULL
                 COMMENT '1002银行存款/2001预收账款/2203应付商户/6001手续费/6602差错损失',
    account_name VARCHAR(64) NOT NULL,
    dc           VARCHAR(8)  NOT NULL COMMENT 'DEBIT 借 / CREDIT 贷',
    amount_cent  BIGINT      NOT NULL COMMENT '金额（分）',
    card_no      VARCHAR(32) NULL,
    merchant_id  BIGINT      NULL,
    biz_date     DATE        NOT NULL,
    created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_entry_line (voucher_no, line_no),
    KEY idx_entry_account_date (account_code, biz_date),
    KEY idx_entry_card (card_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '会计分录';

-- ---------------------------------------------------------------------------
-- 13. 幂等记录（同 biz_no 同 requestHash 返回首次响应；不同 hash 返回 409）
-- ---------------------------------------------------------------------------
CREATE TABLE idempotency_record (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    biz_type          VARCHAR(32)  NOT NULL,
    biz_no            VARCHAR(64)  NOT NULL,
    request_hash      CHAR(64)     NOT NULL COMMENT 'SHA-256(规范化请求体)',
    response_snapshot MEDIUMTEXT   NULL COMMENT '首次响应快照，原样返回',
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_idem_biz (biz_type, biz_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '幂等记录';

-- ---------------------------------------------------------------------------
-- 14. 对账批次
-- ---------------------------------------------------------------------------
CREATE TABLE recon_batch (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    batch_no           VARCHAR(48) NOT NULL,
    channel_code       VARCHAR(32) NOT NULL,
    biz_date           DATE        NOT NULL,
    file_name          VARCHAR(255) NULL,
    total_count        INT         NOT NULL DEFAULT 0 COMMENT '渠道文件行数',
    total_amount_cent  BIGINT      NOT NULL DEFAULT 0,
    matched_count      INT         NOT NULL DEFAULT 0,
    diff_count         INT         NOT NULL DEFAULT 0,
    status             VARCHAR(16) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/CLOSED',
    imported_by        VARCHAR(64) NULL,
    imported_at        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    closed_at          DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_batch_no (batch_no),
    UNIQUE KEY uk_batch_channel_date (channel_code, biz_date),
    KEY idx_batch_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '日终对账批次';

-- ---------------------------------------------------------------------------
-- 15. 对账差错单（长款/短款/金额不符/状态不符）
-- ---------------------------------------------------------------------------
CREATE TABLE recon_diff (
    id                   BIGINT      NOT NULL AUTO_INCREMENT,
    batch_no             VARCHAR(48) NOT NULL,
    channel_txn_no       VARCHAR(64) NULL,
    platform_txn_no      VARCHAR(48) NULL,
    diff_type            VARCHAR(16) NOT NULL
                         COMMENT 'LONG 长款 / SHORT 短款 / AMOUNT 金额不符 / STATUS 状态不符',
    platform_amount_cent BIGINT      NULL,
    channel_amount_cent  BIGINT      NULL,
    platform_status      VARCHAR(16) NULL,
    channel_status       VARCHAR(16) NULL,
    raw_line_no          INT         NULL COMMENT '渠道原始文件行号',
    status               VARCHAR(16) NOT NULL DEFAULT 'OPEN'
                         COMMENT 'OPEN/HANDLED/CLOSED',
    handler              VARCHAR(64) NULL,
    handled_at           DATETIME    NULL,
    handle_type          VARCHAR(16) NULL COMMENT 'SUPPLEMENT/REVERSE/HANG/CLOSE',
    remark               VARCHAR(255) NULL,
    created_at           DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_diff_batch (batch_no),
    KEY idx_diff_type (diff_type),
    KEY idx_diff_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '对账差错单';

-- ---------------------------------------------------------------------------
-- 16. 审计日志（差错处理、密钥轮换、强制退款等敏感操作留痕）
-- ---------------------------------------------------------------------------
CREATE TABLE audit_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    actor       VARCHAR(64)  NOT NULL COMMENT '操作人用户名',
    actor_role  VARCHAR(32)  NULL,
    action      VARCHAR(64)  NOT NULL COMMENT '操作类型',
    target_type VARCHAR(32)  NULL,
    target_id   VARCHAR(64)  NULL,
    detail      TEXT         NULL COMMENT '请求摘要/变更前后值',
    ip          VARCHAR(64)  NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_audit_actor (actor),
    KEY idx_audit_action (action),
    KEY idx_audit_time (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '审计日志';