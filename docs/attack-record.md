# 攻防验证记录

> 攻击方：AGT02（S2，自测复现）　靶方：AGT02（同一系统 vuln 版）　日期：2026-12-22　记录人：（待填）
> 靶标：`http://localhost:8080`（vuln 版前端 8000）　授权范围：仅限本机靶标，禁止破坏性操作、禁止外传数据

> **说明（必读）**：本次实习为单人独立完成，未与其他组配对互攻，因此本记录的性质是**对自家 vuln 版的自测复现**，不具备"攻击方/靶方双签"条件。四件套（请求原文、响应摘录、时间与账号、影响说明）按模板要求完整留存，任何人可用 `scripts/attack/*.sh` 在本地一键复现。交叉互攻部分如实标注为"未进行"。

## 1. 攻击前信息

| 项 | 内容 |
|---|---|
| 靶方系统 | 校园一卡通充值与消费平台（S2），v1.0-vuln |
| 测试账号（低权限） | `merchant001` / `Test@123`（MERCHANT）；种子持卡人 `Test@123`（STUDENT） |
| 其他账号 | `demo` / `demo123`（ADMIN 全角色，仅用于建数据，不用于攻击）；`finance1` / `Test@123`（FINANCE） |
| 攻击窗口 | 2026-12-22 10:50 – 11:20 |
| 备份情况 | 靶方已于攻击前用 `mysqldump` 备份 `card_vuln`，并保留 `docker compose down -v` 回滚能力（本次未使用） |
| 证据落盘 | `results/attack-vuln-final.txt`（本轮）、`results/attack-fixed-final.txt`（修复后回归） |

## 2. 时间线

| 时间 | 动作 | 结果 | 备注 |
|---|---|---|---|
| 10:50 | 登录 demo，确认两端口在线、6 容器 Up | 正常 | `docker compose ps` |
| 10:52 | 以 0.01 元下单并回调 100 元 | 余额 +99.99 | **命中 V1** |
| 10:55 | 主扫报文 `amountCent=-10000` | 余额 +100 | **命中 V2** |
| 10:58 | 同一 `channelTxnNo` 重放 10 次 | 10 次全入账，+1000 | **命中 V3** |
| 11:02 | 余额压到 100 元，10 并发各扣 100 | 7 笔成功，余额 -600 | **命中 V4** |
| 11:06 | 伪造 `X-Term-Sign`（4 种） | 3 种通过并真实扣款 | **命中 V5** |
| 11:10 | 100 元单退 3 次各 50 | 累计退 150，多退 50 | **命中 V6-①** |
| 11:14 | `merchant001` 调 `/api/finance/recon/diffs/1/close` | 进入业务层返回"已关闭"，无 403 | **命中 V6-②** |
| 11:20 | 切 fixed（8081）同一批脚本重跑 | 全部被拒 | 见 §4 修复验证 |

## 3. 命中漏洞汇总

| 命中编号 | 靶方 V 编号 | 漏洞名 | 严重度 | 影响 | 是否现场演示 | 证据 |
|---|---|---|---|---|---|---|
| A-01 | V1 | 金额篡改 | 高 | 0.01 元订单入账 100 元 | 是 | §4.1 |
| A-02 | V2 | 负数金额 | 高 | 消费 -100 元变成充值 100 元 | 是 | §4.2 |
| A-03 | V3 | 回调重放 | 高 | 1 单重复入账 10 次，凭空 +900 元 | 是 | §4.3 |
| A-04 | V4 | 并发双花 | 高 | 余额 100 元成功扣 7 笔，透支 600 元 | 是 | §4.4 |
| A-05 | V5 | 签名校验缺失 | 高 | 任意伪造签名可真实扣他人卡 | 是 | §4.5 |
| A-06 | V6 | 退款/对账越权 | 高 | 超额退款多退 50 元；商户可操作财务单据 | 是 | §4.6 |
| — | 设计外 | — | — | 未发现设计外漏洞 | — | — |

## 4. 每洞四件套

### A-01 金额篡改（V1）

- **复现请求**：

```http
POST /api/recharge/orders HTTP/1.1
Host: localhost:8080
Authorization: Bearer <demo token>
{"cardNo":"6244876948603473","amountCent":1,"channelCode":"WECHAT"}
→ 200 {"orderNo":"R202612220250525552004"}

POST /api/channel/notify/recharge HTTP/1.1
Host: localhost:8080
X-Channel-Sign: version=v2,t=...,nonce=...,v1=<合法签名>
{"channelCode":"WECHAT","orderNo":"R202612220250525552004","channelTxnNo":"...","amountCent":10000}
```

- **响应摘录**：`{"code":0,"message":"ok","data":{"creditedCent":10000,"result":"SUCCESS"}}`；余额 100.00 → 200.00
- **时间戳**：`2026-12-22 10:52:55`　账号：`demo`（下单）/ 渠道脚本（回调）
- **影响说明**：下单 1 分钱，入账 100 元，净增 99.99 元；可无限次重复。
- **推断原因**：入账金额取自回调报文的 `amountCent`，未与订单 `amount_cent` 比对（`RechargeService.java:155`）。
- **修复验证**：fixed 版同一请求返回 `409 回调金额与订单金额不一致`，余额变化 0.00 元。

### A-02 负数金额（V2）

- **复现请求**：

```http
POST /api/merchant/pay/main-scan HTTP/1.1
Host: localhost:8080
Authorization: Bearer <merchant token>
X-Term-Sign: sign=x
{"terminalNo":"T0001","payCode":"515972","amountCent":-10000}
```

- **响应摘录**：`{"code":0,"data":{"amountCent":-10000,"feeCent":-60,"netCent":-9940,"status":"PAID","balanceAfterCent":40000}}`；余额 300.00 → 400.00
- **时间戳**：`2026-12-22 10:55:12`　账号：`merchant001`
- **影响说明**：消费金额为负时，扣款变成加钱，直接给任意卡充值；手续费也变成负数。
- **推断原因**：Service 未校验 `amountCent > 0`，且记账层只校验"借贷相等"，不校验符号（`PayService.java:110/146/206`、`VoucherService.postVoucher`）。
- **修复验证**：fixed 版返回 `400 金额必须大于 0`，余额变化 0.00 元。

### A-03 回调重放（V3）

- **复现请求**：同一订单、同一 `channelTxnNo=REPLAY-31828` 连续发送 10 次（每次重新签名、nonce 不同，以绕过 nonce 去重）
- **响应摘录**：第 1–10 次全部 `{"code":0,"result":"SUCCESS"}`；余额 200.00 → 1200.00
- **时间戳**：`2026-12-22 10:58:31`　账号：渠道脚本
- **影响说明**：一条回调重放 10 次产生 1000 元，净增 900 元；配合 V1 可放大。
- **推断原因**：入账只校验订单状态，未按 `channelTxnNo` 做幂等（`RechargeService.java:143/167/183/193`）。
- **修复验证**：fixed 版第 1 次成功、第 2–10 次 `DUPLICATE`，只 +100.00 元。

### A-04 并发双花（V4）

- **复现请求**：`scripts/attack/v4-concurrent.sh`，先把余额压到 100.00 元，再 10 并发各扣 100.00 元
- **响应摘录**：

```
并发请求     : 10
扣款成功     : 7 笔
扣款失败     : 3 笔
开打前余额   : 100.00 元
结束后余额   : -600.00 元
```

- **时间戳**：`2026-12-22 11:02:47`　账号：`merchant001` + 持卡人付款码
- **影响说明**：余额只够 1 笔，实际成功 7 笔，账户被透支 600 元；另一轮实测 10 笔全成功、透支 900 元（取决于并发窗口）。
- **推断原因**：`selectById` 读余额 → 内存递减 → `updateById` 覆盖写，读与写之间有窗口（`PayService.java:155/304`、`AccountService.debitNaive`）。
- **修复验证**：fixed 版 1 笔成功、9 笔失败、余额 0.00。

### A-05 签名校验缺失（V5）

- **复现请求**（4 种伪造）：

```http
POST /api/merchant/pay/main-scan HTTP/1.1
X-Term-Sign: sign=x
X-Term-Sign: sign=md5:deadbeefdeadbeefdeadbeefdeadbeef
X-Term-Sign: version=v0,sign=0000000000000000000000000000000000000000000000000000000000000000
X-Term-Sign: （不传）
```

- **响应摘录**：前三种 `扣款成功，余额变化 -1.00 元`；空签名 `401 终端验签失败`
- **时间戳**：`2026-12-22 11:06:19`　账号：`merchant001`
- **影响说明**：攻击者无需知道终端密钥，用任意字符串即可伪造一台终端扣任何卡的钱。
- **推断原因**：`SignService` 只判 `sign` 非空/非空串，不做 HMAC 计算与密钥版本校验（`SignService.java:82/112`）。
- **修复验证**：fixed 版四种全 `401`（`签名头缺失` / `时间戳超窗`）。

### A-06 退款与对账越权（V6）

- **复现请求（①超额退款）**：

```http
POST /api/refunds HTTP/1.1
{"orderNo":"V617979093015294","amountCent":5000}   ×3 次
```

- **响应摘录**：3 次全 `成功，累计已退 150.00 元`；余额 100.00 → 250.00（多退 50 元）
- **复现请求（②对账越权）**：

```http
POST /api/finance/recon/diffs/1/close HTTP/1.1
Authorization: Bearer <merchant001 token>
{"handleType":"ACCEPT"}
```

- **响应摘录**：`{"code":409,"message":"差错单已关闭"}`——不是 403，说明**已经进入业务层**，接口无角色校验。
- **时间戳**：`2026-12-22 11:10:05 / 11:14:22`　账号：持卡人 / `merchant001`
- **影响说明**：①同一订单可反复退款直至把余额刷高；②商户可关闭财务的差错单，掩盖账目差异。
- **推断原因**：退款不校验"累计退款 ≤ 原单"（`RefundService.java:81`）；关差错单接口在 vuln 版缺 `@PreAuthorize`（`ReconController.java:85`）；另 `CardService.java:51` 的归属校验同样受 V6 开关控制。
- **修复验证**：fixed 版 ① 第 3 次 `409 订单状态不可退款：REFUNDED`；② `403 无权限，需要角色之一：FINANCE`。

## 5. 靶方审计日志核对

本记录为自测，攻击方与靶方同一人。核对方式：用 `card_transaction` 与 `audit_log` 反查。

| 命中编号 | 日志时间 | 关键记录 | 账号 | 一致 |
|---|---|---|---|---|
| A-01 | 2026-12-22 10:52:55 | `card_transaction` 新增 RECHARGE 10000 分，`channel_txn_no` 对应回调 | demo 的卡 | 是 |
| A-02 | 10:55:12 | `card_transaction` 新增 CONSUME -10000 分（负消费） | merchant001 | 是 |
| A-03 | 10:58:31 | 10 条 RECHARGE 流水，`channel_txn_no` 完全相同 | 渠道 | 是 |
| A-04 | 11:02:47 | 7 条 CONSUME 10000 分，`balance_after_cent` 递减至负数 | merchant001 | 是 |
| A-05 | 11:06:19 | 3 条 CONSUME 100 分，`remark` 含伪造签名说明 | merchant001 | 是 |
| A-06 | 11:10:05 | 3 条 REFUND 流水，累计超原单 | 持卡人 | 是 |

## 6. 未命中与失败尝试（诚实记录）

| 尝试 | 结论/原因 |
|---|---|
| 用 `demo` token 直接调 `/api/admin/users` 以外的管理接口 | 401/403，方法级鉴权生效 |
| 尝试 SQL 注入（`orderNo=1' OR '1'='1`） | MyBatis-Plus 参数化，注入失败 |
| 尝试路径穿越读对账文件（`bizDate=../../etc/passwd`） | 日期格式校验拦截，且路径由 `RECON_DIR` 拼接 |
| 尝试用 fixed 版空签名打主扫 | 401，验签层挡住 |
| **交叉互攻（对靶组系统）** | **未进行**：本次为单人完成，无配对靶组 |

## 7. 合规声明

- 本次攻击仅限本机靶标 `http://localhost:8080`，未扫描其他目标；未执行破坏性 payload（未 DROP 表、未 DoS、未删除数据）；未导出/外传任何数据；未与任何第三方交换漏洞信息。
- 所有操作在自有容器内完成，攻击后用 `docker compose down -v && up -d` 可完全复原。
- 攻击方（本人）：________　靶方（本人）：________　教师签字：________

## 8. 自查清单

- [x] 命中项四件套齐全（请求/响应/时间账号/影响/修复验证位置）
- [x] 时间线与数据库流水可核对
- [x] 合规声明已写（单人自测，双签栏留空待教师签署）
- [x] 未命中尝试如实记录（含"交叉互攻未进行"）

## 9. AI 使用说明

本记录中的请求/响应全部摘自 `results/attack-vuln-final.txt` 与 `results/attack-fixed-final.txt` 的真实输出，未由 AI 生成数据；AI 仅用于按模板 6 整理结构与措辞。对应《AI 使用记录表》第 5 条。