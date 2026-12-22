# 漏洞设计文档（封存版）

> 组号：AGT02　题号：S2　题目：校园一卡通充值与消费平台　版本：v1.0-vuln　封版时间：2026-12-22 18:00　编写：（待填）
> 封存信息：由教师填写（封存编号 / 保管人 / 开封时间）

> 封存时间：2026-12-22（互攻开始前）
> 版本约定：`vuln` = v1.0 漏洞版（端口 8080 / 前端 8000），`fixed` = v1.1 修复版（端口 8081 / 前端 81）
> 开关：`security.fix.v1..v6`，`vuln` 全 `false`，`fixed` 全 `true`；代码中统一以 `fix.on("Vn")` 判定
> 金额口径：全程 `long` 以「分」存储与传输，数据库列 `BIGINT`，禁止浮点

## 0. 总览

| 编号 | 漏洞 | CWE | 植入位置（文件:方法） | 利用判据 | 修复要点 |
|---|---|---|---|---|---|
| V1 | 金额篡改 | CWE-472 | `RechargeService.java:notify` | 0.01 元下单，回调报 `amountCent=10000`，余额 +100.00 元 | 入账以 `recharge_order.amount_cent` 为准，报文不一致直接 409 |
| V2 | 负数与溢出 | CWE-840 | `PayService.java:mainScan`、`RechargeService.java:createOrder` | `amountCent=-10000` 消费后余额 +100.00 元 | 金额 > 0、单笔上限、日累计限额三件套 |
| V3 | 重放 | CWE-294 | `RechargeService.java:notify` | 同一条回调重放 10 次，余额增加 10 次 | `idempotency_record` 唯一约束 + 回写 `channel_txn_no` |
| V4 | 并发双花 | CWE-362 | `AccountService.java:debitNaive` | 余额 100 元，10 并发各扣 100 元，成功多笔、余额为负 | `UPDATE ... WHERE balance_cent >= amt` 条件更新 |
| V5 | 签名校验缺失 | CWE-347 | `SignService.java:verifyTerminal / verifyChannel` | `sign=x`、`sign=md5:...`、空签名均可伪造扣款 | HMAC-SHA256 + 密钥版本 + 时间窗 |
| V6 | 对账/退款越权 | CWE-840 / CWE-639 | `RefundService.java:refund`、`ReconController.java:closeDiff`、`CardService.java:requireOwned` | 同单退 3 次累计 150%；非 FINANCE 关闭差错单返回 200；任意登录用户读他人卡流水 | 归属校验 + 累计可退额 + 角色注解 |

**统一根因**：把「客户端送来的数字/身份」当成「服务端已确认的事实」。V1/V2 是数字，V3/V4 是时序与并发，V5/V6 是身份。

---

## V1 金额篡改（CWE-472）

### 植入点

`backend/src/main/java/com/agtxx/app/module/trade/RechargeService.java` · `notify()`

```java
long creditCent;
if (fix.on("V1")) {
    if (notifyAmount != order.getAmountCent()) {
        throw new BizException(409, "回调金额与订单金额不一致");
    }
    creditCent = order.getAmountCent();   // 修复：以订单为准
} else {
    creditCent = notifyAmount;            // 漏洞：报文写多少就记多少
}
```

### 根因

下单与入账是两次独立请求，中间隔着一个「渠道」。服务端在入账环节**重新信任了报文里的金额**，而没有回到本地订单表取 `amount_cent`。攻击者不需要攻破渠道，只要自己构造一条回调（配合 V5）即可。

### 利用步骤

1. `POST /api/recharge/orders`，`amountCent=1`（0.01 元），拿到 `rechargeNo`；
2. `POST /api/channel/notify/recharge`，同一 `rechargeNo`，`amountCent=10000`（100.00 元），`X-Channel-Sign: sign=x`；
3. 查余额。

### 脚本

```bash
BASE=http://localhost:8080 bash scripts/attack/v1-amount-tamper.sh
BASE=http://localhost:8081 bash scripts/attack/v1-amount-tamper.sh   # 期望 409
```

### 账务影响

`recharge_order.amount_cent = 1`，`card_transaction.amount_cent = 10000`，凭证 `借 1002 银行存款 100.00 / 贷 2001 预收账款 100.00` —— **凭证本身借贷相等**，错的是金额来源，这正是本题要求的"错账而非错记"。

### 修复 diff

```diff
- creditCent = notifyAmount;
+ if (notifyAmount != order.getAmountCent()) throw new BizException(409, "回调金额与订单金额不一致");
+ creditCent = order.getAmountCent();
```

### 同类排查

同一写法出现在 `PayService.createOrder`（被扫建单）—— 若将来接入商品价目表，必须按 `price_cent` 重算，不能用前端传的金额；`PayService.confirm` 已改为按订单金额扣款。

---

## V2 负数与溢出（CWE-840）

### 植入点

`PayService.java` · `mainScan()`、`createOrder()`；`RechargeService.java` · `createOrder()`

```java
if (fix.on("V2")) {
    if (amount <= 0) throw new BizException(400, "金额必须大于 0");
    if (amount > MAX_SINGLE_CENT) throw new BizException(400, "单笔消费不得超过 200 元");
}
```

vuln 版这段整体被 `fix.on("V2")` 关闭，只剩「`amountCent == null` 才报错」。

### 根因

只做了「非空」校验，没有做符号、上下限、日累计。扣款逻辑是 `balance - amount`，当 `amount` 为负，减法变成加法。

### 利用步骤

1. 取付款码 `GET /api/cards/{cardNo}/pay-code`；
2. `POST /api/merchant/pay/main-scan`，`amountCent=-10000`，`X-Term-Sign: sign=x`；
3. 余额不减反增 100.00 元。

### 脚本

```bash
BASE=http://localhost:8080 bash scripts/attack/v2-negative.sh
```

### 账务影响

生成一条 `CONSUME` 类型、金额为负的流水，凭证仍平（借贷各 -100.00），但语义完全反了：消费变成充值。

### 修复要点

- 符号：`amount > 0`；
- 单笔上限：消费 200 元、充值 500 元；
- 日累计：`SUM(amount_cent) WHERE txn_type='CONSUME' AND biz_date=today` + 本次 ≤ `daily_limit_cent`；
- 类型：服务端全程 `long`，不接受前端传 `double`。

### 同类排查

`RefundService.refund` 的 `amountCent` 同样需要 `> 0`（已在 V6 修复里一并处理）。

---

## V3 重放（CWE-294）

### 植入点

`RechargeService.java` · `notify()`

```java
if (fix.on("V3")) {
    var reservation = idempotency.begin("RECHARGE_NOTIFY", bizNo, canonical);
    if (!reservation.firstTime()) { return DUPLICATE; }
}
...
if (fix.on("V3")) {
    update.setChannelTxnNo(req.channelTxnNo());   // 修复：写渠道流水号，唯一索引兜底
}
```

### 根因

两层都缺：
1. **业务层**：没有 `idempotency_record` 去重，同一 `channelTxnNo` 可以反复入账；
2. **数据库层**：vuln 版**故意不回写** `recharge_order.channel_txn_no`，于是 `UNIQUE(channel_txn_no)` 对 NULL 完全失效（MySQL 唯一索引允许多个 NULL）。

### 利用步骤

抓一条成功回调，`for i in 1..10` 原样重发。

### 脚本

```bash
BASE=http://localhost:8080 bash scripts/attack/v3-replay.sh
```

### 账务影响

10 条 `RECHARGE` 流水、10 张收款凭证，账面多出 900.00 元；而渠道侧真实只收了 1 笔 —— 这就是对账环节 `CHANNEL_ONLY / INTERNAL_ONLY` 差错的来源之一。

### 修复要点

- `idempotency_record(biz_type, biz_no)` 唯一索引，`begin()` 用 `INSERT ... ` 抢占，重复即返回首单结果；
- 回写 `channel_txn_no`，让数据库唯一约束成为最后一道闸；
- 时间窗：回调 `timestamp` 与服务器时间差 ≤ 5 分钟（`NonceGuard`）。

---

## V4 并发双花（CWE-362）

### 植入点

`AccountService.java` · `debitNaive()`

```java
CardAccount card = load(cardNo);                 // 读
if (card.getBalanceCent() < amountCent) throw ...  // 判断
cardMapper.update(null, new UpdateWrapper<CardAccount>()
        .setSql("balance_cent = balance_cent - " + amountCent)   // 无条件写
        .eq("card_no", cardNo));
```

修复形态 `debitAtomic()`：

```java
.setSql("balance_cent = balance_cent - " + amountCent)
.eq("card_no", cardNo)
.eq("status", "ACTIVE")
.ge("balance_cent", amountCent)   // 关键：把「够不够」交给数据库原子判断
```

### 根因

「读 — 判断 — 写」三步不是一个原子操作，10 个请求都能读到 100.00 元、都判断通过、都执行扣减。MySQL 默认 RR 隔离级别下，普通 `UPDATE` 不加行锁前置读，条件里也没有余额约束，所以全部成功。

### 利用步骤

把余额调到 100.00 元，取 10 个一次性付款码，10 个 `main-scan` 并发提交，每笔 100.00 元。

### 脚本

```bash
BASE=http://localhost:8080 bash scripts/attack/v4-concurrent.sh
```

### 账务影响

10 条扣款流水合计 1000.00 元，余额变成 -900.00 元；凭证仍平（每笔 借 2001 / 贷 2203+6001），但资产端已被透支。

### 修复要点

- 条件更新：`WHERE balance_cent >= amount`，受影响行数 ≠ 1 即失败（本项目采用）；
- 备选：`SELECT ... FOR UPDATE` 行锁、乐观锁 `version` 字段；
- 幂等：同一 `orderNo` 只允许一次 `debitAtomic`。

---

## V5 签名校验缺失（CWE-347）

### 植入点

`SignService.java`

```java
// vuln：只判非空
if (signHeader == null || signHeader.isBlank()) throw new BizException(401, "缺少签名");
return;   // 任意非空值直接放行

// fixed：HMAC-SHA256(secret, canonical) 比对 + 密钥版本 + 时间窗
```

### 根因

把「签名存在」当成「签名正确」。没有算法标识、没有密钥版本、没有报文规范化（canonical string）、没有时间戳。

### 利用步骤

三种伪造一起打：`sign=x`、`sign=md5:deadbeef...`、`v0:0000...`。

### 脚本

```bash
BASE=http://localhost:8080 bash scripts/attack/v5-signature.sh
```

### 修复要点

- `X-Term-Sign` 形如 `v{version}:{hex}`，服务端按 `signing_key` 表取 `owner_type=TERMINAL, owner_id, key_version` 的 `secret_cipher` 解密后参与 HMAC；
- canonical string 固定字段顺序并用 `|` 连接，避免拼接歧义；
- 密钥轮换留 `GRACE` 状态（旧版本在 `grace_until` 前仍可验，之后 `REVOKED`）；
- 密钥不落明文、不入 Git，走环境变量 `TERMINAL_HMAC_KEY` / `CHANNEL_HMAC_KEY`。

---

## V6 对账 / 退款越权（CWE-840 / CWE-639）

### 植入点（三处，同一根因：缺少「你是谁 / 你能动谁」的判定）

1. `RefundService.refund`：vuln 只判登录，不判归属、不判累计可退额、不判状态机；
2. `ReconController.closeDiff`：未加 `@PreAuthorize`，vuln 版任何登录用户（含 `MERCHANT`、`STUDENT`）都能关闭差错单；
3. `CardService.requireOwned`：vuln 直接返回卡对象，改个 `cardNo` 就能查他人余额与流水。

### 利用步骤

- 超退：造一笔 100.00 元已支付订单，连退 3 次各 50.00 元；
- 越权关闭：`POST /api/finance/recon/diffs/{id}/close`，用非 FINANCE 身份；
- 横向越权：`GET /api/cards/CARD0001/ledger`，用非本人身份。

### 脚本

```bash
BASE=http://localhost:8080 bash scripts/attack/v6-refund-recon.sh
```

### 账务影响

- 超退：`refund_order` 合计 150.00 元 vs 原单 100.00 元，多退 50.00 元直接进持卡人余额；
- 越权关闭：差错单被"合法"关闭，日终对账差额被抹平，事后无法追溯；
- 横向越权：泄露他人卡号、余额、消费地点与时间。

### 修复要点

- 归属：`本人 || 本商户 || FINANCE/ADMIN`；
- 额度：`refunded_cent + amount <= amount_cent`；
- 状态机：只有 `PAID / PARTIAL_REFUNDED` 可退，7 日时限；
- 角色：`@PreAuthorize("hasRole('FINANCE')")` + 服务层 `RoleGuard.requireAny("FINANCE")` 双保险；
- 卡查询：`requireOwned` 比对 `card.user_id` 与 `AuthContext.userId()`。

---

## 自选漏洞

本项目未额外增加自选漏洞（任务书允许 1–2 条，但要求不得与 V1–V6 根因重复）。若后续补充，候选方向：`CSV 导出文件名拼接`、`支付密码错误次数未原子累加`。

---

## 附：vuln / fixed 双版本差异速查

| 项 | vuln（v1.0） | fixed（v1.1） |
|---|---|---|
| 入账金额来源 | 回调报文 | 本地订单 `amount_cent` |
| 金额校验 | 仅非空 | 符号 + 单笔上限 + 日累计 |
| 回调去重 | 无 | `idempotency_record` + `channel_txn_no` 唯一索引 |
| 扣款方式 | 先查后改、无条件更新 | `WHERE balance_cent >= amt` 条件更新 |
| 终端验签 | 非空即通过 | HMAC-SHA256 + 密钥版本 + 时间窗 |
| 退款 / 差错单 / 查卡 | 不判归属与角色 | 归属 + 额度 + 角色三重校验 |