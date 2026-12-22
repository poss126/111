# 修复报告

> 组号：AGT02　题号：S2　题目：校园一卡通充值与消费平台　版本：v1.1-fixed　日期：2026-12-22　编写：（待填）
> 基线：`v1.0-vuln`（提交 `f1e4c8a`）　修复提交范围：`f1e4c8a..01b1a8a`
> 修复方式：**同源双版本**——不维护两套代码，用 `security.fix.v1..v6` 六个开关在根因处分叉；`vuln` 全 `false`、`fixed` 全 `true`

## 1. 修复总表

| 漏洞 | 来源 | 根因一句话 | 修复位置 | 回归用例 | fixed 验证 |
|---|---|---|---|---|---|
| V1 金额篡改 | 设计 V1 / 自测 A-01 | 入账金额直接取回调报文，未与订单比对 | `RechargeService.java:155-164` | SEC-01 | 409 回调金额与订单金额不一致 |
| V2 负数金额 | 设计 V2 / 自测 A-02 | Service 与记账层均不校验金额符号 | `PayService.java:110,146,206`、`RechargeService.java:67` | SEC-02 | 400 金额必须大于 0 |
| V3 回调重放 | 设计 V3 / 自测 A-03 | 只判订单状态，未按 `channelTxnNo` 幂等 | `RechargeService.java:143-151,167,183-197` | SEC-03 | 第 2–10 次 DUPLICATE |
| V4 并发双花 | 设计 V4 / 自测 A-04 | 先查后改，写操作不带 `balance >= amount` 条件 | `AccountService.debitAtomic:60-73` vs `debitNaive:77-91` | SEC-04 | 1 笔成功、余额 0 |
| V5 验签缺失 | 设计 V5 / 自测 A-05 | 只判 `sign` 非空，不算 HMAC、不校验时间窗与 nonce | `SignService.java:82-107,112-120` | SEC-05 | 四种伪造全 401 |
| V6 越权 | 设计 V6 / 自测 A-06 | 卡归属、退款额度/归属、关差错单角色全缺校验 | `CardService.java:49-63`、`RefundService.java:81-110`、`ReconController.java:85` | SEC-06/07 | 403 / 409 |
| 设计外 | — | 未发现 | — | — | — |

## 2. 每个漏洞的修复详情

### V1 金额篡改（CWE-472）

- **问题描述**：下单 1 分钱，回调报文写 `amountCent=10000`，账户入账 100 元。影响所有充值入账。
- **根因分析**：入账金额 `creditCent` 直接取自 `req.amountCent()`，服务端把**不可信报文**当成事实来源。原始代码在 `module/trade/RechargeService.java:153-164`：

```java
// 漏洞：报文写多少就记多少
long creditCent = notifyAmount;
```

- **修复方案**：改为**以订单为事实来源**，报文金额只用于一致性校验；不一致直接 409，不修正、不"取较小值"（避免静默容错掩盖攻击）。

```java
if (fix.on("V1")) {
    // 修复：以订单金额为准，报文金额必须一致
    if (notifyAmount != order.getAmountCent()) {
        throw new BizException(409, "回调金额与订单金额不一致");
    }
    creditCent = order.getAmountCent();
} else {
    creditCent = notifyAmount;
}
```

- **修复后验证**：fixed 版同一 payload → `409 回调金额与订单金额不一致`，余额变化 0.00 元（`results/attack-fixed-final.txt`）。
- **同类排查**：`grep -rn "req.amountCent()\|req.getAmount()" backend/` 共 3 处——`RechargeService.notify`（已修）、`PayService.mainScan`（金额是商户主动发起，但已加 `> 0` 与日限额）、`RefundService.refund`（已加累计校验）。**原则：入账金额只能来自本地已落库的单据**。
- **修复意见**：任何"外部系统告诉我们金额"的场景，都要落一条本地订单，入账时以本地为准、外部只做校验。

### V2 负数金额（CWE-840）

- **问题描述**：主扫 `amountCent=-10000`，余额从 300 涨到 400，扣款变充值；手续费同时变负。
- **根因分析**：两层都没拦——Service 没做符号校验，`VoucherService.postVoucher` 只有 `debit != credit` 的判断（当初为了让 V2 能打出来，特意把 `debit <= 0` 的检查去掉了）。钱在记账层"借=贷"就通过了。
- **修复方案**：在**业务入口**校验符号，并补日累计限额；记账层保持"只校验借贷相等"的纯粹性，符号校验归业务层。

```java
// PayService:110 / 146 / 206
if (fix.on("V2")) {
    if (amountCent == null || amountCent <= 0) {
        throw new BizException(400, "金额必须大于 0");
    }
}
```

- **修复后验证**：fixed `400 金额必须大于 0`，余额 0.00 变化。
- **同类排查**：`grep -rn "amountCent\|amount_cent" backend/src/main/java | grep -i "if\|throw"` 逐条确认 5 个入口（充值下单、回调、主扫、被扫建单、退款）都有 `> 0`；对账文件里的金额列也做了 `<= 0` 记为异常。
- **修复意见**：金额用 `long` + **入口处立即校验符号**；不要让"符号"穿过两层还不被检查。

### V3 回调重放（CWE-294）

- **问题描述**：同一 `channelTxnNo` 重放 10 次，每次重新签名（nonce 不同），10 次全部入账，凭空 +900 元。
- **根因分析**：入账前只判 `order.getStatus()`，而漏洞版**更新订单时不写 `channelTxnNo`**，唯一索引没有生效的机会；也没有幂等表。

```java
// 漏洞版：不写 channel_txn_no，也不查幂等表
RechargeOrder update = new RechargeOrder();
update.setStatus("PAID");
orderMapper.updateById(update);
```

- **修复方案**：双保险——① 幂等表 `idempotency_record(scope, idem_key)` 先占位（唯一键，并发下只有一个成功）；② 订单表写入 `channel_txn_no` 并靠唯一索引兜底；③ 已支付订单直接返回 `DUPLICATE`。

```java
if (fix.on("V3")) {
    String bizNo = req.channelTxnNo() == null ? order.getRechargeNo() : req.channelTxnNo();
    var reservation = idempotency.begin("RECHARGE_NOTIFY", bizNo, canonical);
    if (!reservation.firstTime()) {
        return Map.of("result", "DUPLICATE", "message", "重复回调，已幂等返回");
    }
}
...
if (fix.on("V3")) { update.setChannelTxnNo(req.channelTxnNo()); }
```

- **修复后验证**：1 / 10 成功，9 次 `DUPLICATE`，只 +100.00 元。
- **同类排查**：`grep -rn "channelTxnNo" backend/`；除充值回调外，主扫用付款码 `GETDEL` 天然一次性，退款用 `refund_order` 唯一键 + 累计校验。
- **修复意见**：幂等要落在**数据库唯一键**上，不要只靠"先查再写"——并发下来还是会重复。

### V4 并发双花（CWE-362）

- **问题描述**：余额 100 元，10 个并发各扣 100 元，实测 7 笔成功、余额 -600（另一轮 10 笔全成功、-900）。
- **根因分析**：`debitNaive` 先 `load()` 判断余额，再用**不带余额条件**的 `UPDATE` 递减。10 个线程读到的是同一份旧余额，判断全部通过，写操作各自扣减，最终透支。

```java
// 漏洞形态（AccountService.java:77-91）
CardAccount card = load(cardNo);
if (card.getBalanceCent() < amountCent) { throw new BizException(409, "余额不足"); }
long before = card.getBalanceCent();
cardMapper.update(null, new UpdateWrapper<CardAccount>()
        .setSql("balance_cent = balance_cent - " + amountCent)   // 没有 WHERE balance >= amount
        .eq("card_no", cardNo));
```

- **修复方案**：把判断交给数据库——`UPDATE ... SET balance = balance - ? WHERE card_no = ? AND status = 'ACTIVE' AND balance >= ?`，受影响行数不为 1 就抛"余额不足"。一条 SQL 内完成"校验+扣减"，天然原子。

```java
// 修复形态（AccountService.java:60-73）
int rows = cardMapper.update(null, new UpdateWrapper<CardAccount>()
        .setSql("balance_cent = balance_cent - " + amountCent)
        .eq("card_no", cardNo)
        .eq("status", "ACTIVE")
        .ge("balance_cent", amountCent));     // 关键：这里是条件，不是内存判断
if (rows != 1) { throw new BizException(409, "余额不足或卡状态异常"); }
```

- **修复后验证**：10 并发 → 1 成功、9 失败、余额 0.00。
- **同类排查**：`grep -rn "selectById\|load(" backend/ | grep -i balance`；确认所有余额变动（充值加、消费减、退款加）都走 `AccountService.credit/debitAtomic` 的原子写法，没有第二处"读-改-写"。
- **修复意见**：余额、库存、额度这类"有下限的计数"，判断必须写进 `WHERE`，不要写在 Java 里。

### V5 验签缺失（CWE-347）

- **问题描述**：`X-Term-Sign: sign=x`（任意字符串）即可扣任意卡 1.00 元，三种伪造全部成功；只有完全不带签名才 401。
- **根因分析**：漏洞形态只判"签名非空"，把协议层当成了形式。

```java
// 漏洞形态（SignService.java:82-88）
if (!fix.on(vulnId)) {
    if (parts == null || parts.signature() == null || parts.signature().isEmpty()) {
        throw new BizException(401, "验签失败");
    }
    return;   // 有值就放行
}
```

- **修复方案**：完整实现四要素——密钥版本解析、时间窗 ±300 秒、nonce 一次性（Redis）、HMAC-SHA256 + 常量时间比较。

```java
if (parts.timestamp() <= 0 || Math.abs(now - parts.timestamp()) > TIME_WINDOW_SECONDS) {
    throw new BizException(401, "验签失败：时间戳超出 300 秒窗口");
}
if (!nonceGuard.tryUse("channel:" + channelCode, parts.nonce())) {
    throw new BizException(401, "验签失败：nonce 已使用（疑似重放）");
}
String secret = resolveSecret("CHANNEL", channelCode, parts.version());
String expected = HmacUtil.hmacSha256Hex(secret, canonical + "|" + parts.timestamp() + "|" + parts.nonce());
if (!HmacUtil.constantTimeEquals(expected, parts.signature())) {
    throw new BizException(401, "验签失败：签名不匹配");
}
```

- **修复后验证**：四种伪造全 401（`签名头缺失` / `时间戳超窗`）。
- **同类排查**：渠道回调 `verifyChannel`、终端主扫/被扫 `verifyTerminal` 两处均已按同一模式实现；`grep -rn "verifyChannel\|verifyTerminal"` 确认所有渠道/终端入口都调用了。
- **修复意见**：签名校验必须"算出来比对"，不能"看起来有没有"；比较用常量时间，避免时序侧信道。

### V6 越权（CWE-840 + CWE-639）

- **问题描述**：① 100 元订单退 3 次各 50 元，累计退 150 元（多退 50）；② `merchant001` 成功进入关差错单的业务逻辑（返回"已关闭"而非 403）；③ 持卡人 A 可读持卡人 B 的流水。
- **根因分析**：三处都是"该有的判断没有"——退款不校验累计额度与归属、关差错单缺 `@PreAuthorize`、取卡不校验 `userId`。

```java
// 漏洞形态（CardService.java:49-53）
public CardAccount requireOwned(String cardNo) {
    CardAccount card = findByNo(cardNo);
    if (!fix.on("V6")) { return card; }     // 直接返回，改个 cardNo 就能看别人
    ...
}
```

- **修复方案**：把"归属 + 额度 + 角色"三类判断补齐，并统一放在 Service 的方法入口。

```java
// 退款：状态机 + 7 日时限 + 累计额度 + 归属
if (!Set.of("PAID", "PARTIAL_REFUNDED").contains(order.getStatus())) {
    throw new BizException(409, "订单状态不可退款：" + order.getStatus());
}
long refunded = order.getRefundedCent() == null ? 0L : order.getRefundedCent();
if (refunded + amount > order.getAmountCent()) {
    throw new BizException(409, "累计退款额超过原单金额（已退 " + refunded + " 分…）");
}
// 取卡：非特权角色必须 userId 相等
if (!privileged && !user.userId().equals(card.getUserId())) {
    throw new BizException(403, "无权访问该卡");
}
```

- **修复后验证**：① 第 3 次 `409 订单状态不可退款：REFUNDED`（前两次已退满 100）；② `403 无权限，需要角色之一：FINANCE`；③ 他人流水 403。
- **同类排查**：`grep -rn "requireOwned\|@PreAuthorize" backend/` 逐个接口核对权限矩阵（见《详细设计》§5.2）；确认 `AdminController` 全部写操作都有 `@PreAuthorize` 且写 `audit_log`。
- **修复意见**：对象级权限（这条数据是不是我的）必须写在 Service；功能级权限（这个角色能不能用这个接口）用 `@PreAuthorize`。两者不能互相替代。

## 3. 同类排查汇总

| 搜索关键词（grep） | 命中位置 | 处置 | 结论 |
|---|---|---|---|
| `req.amountCent()` | `RechargeService:155`、`PayService:110/206`、`RefundService:78` | 逐处判断是否作为入账依据 | 仅回调处曾作为依据，已改 |
| `setSql("balance_cent` | `AccountService:48/63/87` | 检查是否有 `WHERE balance >= ?` | `credit` 不需下限；`debitAtomic` 有；`debitNaive` 无（仅漏洞版使用） |
| `getStatus()` | `RechargeService:167`、`PayService`、`RefundService:86` | 检查状态机是否完整 | 已补 `PARTIAL_REFUNDED` 分支 |
| `channelTxnNo` | `RechargeService:144/185/194` | 检查幂等键 | 已加幂等表 + 唯一索引 |
| `@PreAuthorize` | 5 个 Controller 共 17 处 | 对照权限矩阵 | 缺失 1 处（关差错单），已补 |
| `requireOwned` | `CardService:49`，调用方 4 处 | 检查是否所有取卡都经过它 | `ledger` 接口曾绕过，已改为经 `requireOwned` |
| `sign` / `X-Term-Sign` | `SignService:82/112`、两个 Controller | 检查是否有"只判非空"的残留 | 仅漏洞版分支保留，fixed 走完整校验 |

## 4. 安全回归测试结果

| 用例 | 结果 | 证据 |
|---|---|---|
| SEC-01 V1 金额篡改 | 通过（409 拒绝，余额不变） | `results/attack-fixed-final.txt` |
| SEC-02 V2 负数 | 通过（400 拒绝） | 同上 |
| SEC-03 V3 重放 | 通过（1/10 入账） | 同上 |
| SEC-04 V4 并发 | 通过（1 笔成功，余额 0.00） | 同上 |
| SEC-05 V5 伪造签名 | 通过（4 种全 401） | 同上 |
| SEC-06 V6 超退/关单 | 通过（409 / 403） | 同上 |
| SEC-07 V6 越权读流水 | 通过（403） | `CardService.requireOwned` 生效，页面与脚本均可复现 |

## 5. 安全编码规范增补

### 规范 1：入账金额只能来自本地单据，外部报文只做一致性校验

- **理由**：V1 的根因是把不可信报文的金额当事实。
- **反例**：`long credit = req.amountCent();  accountService.credit(cardNo, credit, ...)`
- **正例**：`if (req.amountCent() != order.getAmountCent()) throw new BizException(409,"金额不一致"); accountService.credit(cardNo, order.getAmountCent(), ...)`
- **检查方法**：`grep -rn "req\.amount" backend/`，凡出现在"入账/扣款"参数位置即视为缺陷。
- **来源**：V1（`RechargeService.java:155`）。

### 规范 2：有下限的计数（余额/库存/额度）必须把判断写进 SQL 的 WHERE

- **理由**：V4 证明"Java 里判断 + 再 UPDATE"在并发下必然失效。
- **反例**：`if (card.getBalance() < amt) throw ...; update set balance = balance - amt where card_no = ?;`
- **正例**：`int rows = update set balance = balance - amt where card_no = ? and balance >= amt; if (rows != 1) throw ...;`
- **检查方法**：`grep -rn "setSql(\"balance\|setSql(\"stock" backend/`，逐条确认是否带 `.ge(...)`；单测用 10 并发断言仅 1 笔成功。
- **来源**：V4（`AccountService.java:77-91`）。

### 规范 3：幂等键必须落到数据库唯一索引，不能只靠"先查后写"

- **正例**：`INSERT INTO idempotency_record(scope, idem_key) ...`（唯一键冲突即视为重复）；配合业务表 `channel_txn_no` 唯一索引做第二道兜底。
- **检查方法**：检查每个"外部可能重发"的接口是否有 `UNIQUE KEY`；用脚本重放 10 次断言仅 1 次生效。
- **来源**：V3（`RechargeService.java:143-151`）。

### 规范 4：验签必须"算出来比对"，且比较用常量时间

- **反例**：`if (sign == null || sign.isEmpty()) throw ...;  // 有值就放行`
- **正例**：时间窗校验 → nonce 一次性 → `HMAC-SHA256(canonical|t|nonce)` → `constantTimeEquals`。
- **检查方法**：`grep -rn "isEmpty()" backend/ | grep -i sign`，命中即人工复核。
- **来源**：V5（`SignService.java:82`）。

### 规范 5：对象级权限写在 Service，功能级权限用 `@PreAuthorize`，两者都要有

- **反例**：只在 Controller 判角色，Service 里按 `cardNo` 直查就返回。
- **正例**：Controller 上 `@PreAuthorize("hasRole('FINANCE')")` + Service 内 `requireOwned(cardNo)`。
- **检查方法**：对照权限矩阵逐接口核对；`grep -rn "findByNo\|selectById" backend/ | grep -v "requireOwned"` 找漏网。
- **来源**：V6（`CardService.java:49`、`RefundService.java:81`、`ReconController.java:85`）。

## 6. 回归与遗留

- **P0 全量回归**：20 条功能用例全部通过；6 个容器 `Up`；两前端 200 且 `/api` 反代正常；试算平衡借方合计 = 贷方合计 = 8862.00 元，差额 0.00。
- **遗留问题**：
  1. `signing_key.secret_cipher` 目前存明文（列名有误导性），生产应改为 KMS/信封加密——已在 README 与漏洞设计文档中声明；
  2. 并发仅测到 10 并发，未做百级压测；
  3. 交叉互攻未进行（单人）；
  4. 报告/日志中的姓名、学号待填。

## 7. 自查清单

- [x] 6 个漏洞全部有根因/修复/验证，设计外漏洞如实写"未发现"
- [x] 每个漏洞有同类排查结论（7 条 grep 关键词与处置）
- [x] 5 条规范增补，均有正反例与检查方法
- [x] 修复可在 Git 查证（`f1e4c8a..01b1a8a`）

## 8. AI 使用说明

diff 片段全部从当前仓库源码复制（行号经 `grep -n` 校准），未由 AI 编造；AI 用于组织"根因—修复—验证—同类排查"的叙述结构。对应《AI 使用记录表》第 6 条。