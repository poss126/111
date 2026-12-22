# AGT02 · S2 校园一卡通充值与消费平台

《计算机系统专题课程实习（安全编程实践 · S 系列）》S2 题目实现。
同一套业务代码，两个版本：`vuln`（v1.0，植入 6 个漏洞）与 `fixed`（v1.1，全部修复），各自连独立数据库，同时运行、可对照演示。

## 1. 端口与账号

| 版本 | 前端 | 后端 | 库 |
|---|---|---|---|
| vuln（v1.0 漏洞版） | http://localhost:8000 | http://localhost:8080 | `card_vuln` |
| fixed（v1.1 修复版） | http://localhost:81 | http://localhost:8081 | `card_fixed` |

| 账号 | 密码 | 角色 | 用途 |
|---|---|---|---|
| `demo` | `demo123` | ADMIN（继承 STUDENT / MERCHANT / FINANCE） | 全功能演示 |
| `finance1` | `Test@123` | FINANCE | 对账导入、差错处理 |
| `merchant001` | `Test@123` | MERCHANT | 商户建单 / 主扫 |
| 种子持卡人 | `Test@123` | CARD_HOLDER（代码中映射为 STUDENT） | 卡与流水 |

> MySQL 未映射到宿主端口，只在 compose 网络内可达（`mysql:3306`）。

## 2. 启动

```bash
cd /mnt/d/work/AGT02-S2-card        # WSL 内
docker compose up -d                # 首次构建约 8 分钟；之后改代码重建约 10 秒
docker compose ps
```

前置条件：`.env` 已存在（参考 `.env.example`），含 `MYSQL_ROOT_PASSWORD`、`JWT_SECRET`、`CHANNEL_HMAC_KEY`、`TERMINAL_HMAC_KEY`。

> **保持 WSL 常驻**：WSL2 默认 60 秒无活动就回收发行版，dockerd 与所有容器会一起重启。
> 启动 `wsl -d Ubuntu -u root --exec sleep infinity` 保活（已配开机启动项 `WSL-Ubuntu-KeepAlive`）。
> **不要同时运行 Docker Desktop**：它会与 WSL 内自装的 Docker Engine 争抢，周期性 stop `docker.service`。

## 3. 目录结构

```
backend/                Spring Boot 3.3.5 + MyBatis-Plus + Flyway + JWT
  src/main/java/com/agtxx/app/
    domain/{entity,mapper}/     16 实体 + 16 Mapper
    module/{auth,card,trade,ledger,recon,admin,audit}/
    security/                   FixSwitch / JwtAuthFilter / AuthContext / RoleGuard
  src/main/resources/db/migration/
    V3__s2_schema.sql           16 张业务表
    V4__add_opening_balance.sql 期初余额字段
frontend/               Vue 3 + Vite + Element Plus（Layout / Cards / Merchant / Finance / Admin）
scripts/
  seed/                 种子导入与流水链重算
  attack/               V1–V6 攻击脚本 + lib.sh
seed/recon/             对账文件（2026-12-16 / 17 / 18，各 5 万行）
report/                 漏洞设计文档、实验报告、实习日志
results/                攻防回归输出
```

## 4. 漏洞开关

`application-vuln.yml` / `application-fixed.yml` 中：

```yaml
security:
  fix:
    v1: false   # 金额篡改
    v2: false   # 负数与溢出
    v3: false   # 重放
    v4: false   # 并发双花
    v5: false   # 签名校验缺失
    v6: false   # 对账 / 退款越权
```

`vuln` 全 `false`，`fixed` 全 `true`；代码统一用 `fix.on("Vn")` 判定，改配置即切换行为，不改代码。

## 5. 攻防脚本

```bash
cd scripts/attack

# vuln：期望全部打穿
BASE=http://localhost:8080 bash v1-amount-tamper.sh     # 0.01 元下单 → 回调 100 元
BASE=http://localhost:8080 bash v2-negative.sh          # 消费 -100 元 → 余额 +100
BASE=http://localhost:8080 bash v3-replay.sh            # 同一回调重放 10 次
BASE=http://localhost:8080 bash v4-concurrent.sh        # 10 并发各扣 100 元
BASE=http://localhost:8080 bash v5-signature.sh         # 伪造签名
BASE=http://localhost:8080 bash v6-refund-recon.sh      # 超退 + 商户关差错单

# fixed：期望全部拦截（409 / 400 / DUPLICATE / 1 笔 / 401 / 409+403）
BASE=http://localhost:8081 bash v1-amount-tamper.sh
```

脚本会自动开卡、垫余额（`ensure_balance`），无需手工准备数据。
在 8081 上运行时会自动从库里取真实密钥生成**合法签名**，以便绕开 V5 验签层，单独观察 V1/V2/V3/V4/V6 的修复效果。

## 6. 账务与对账

- 科目：`1002 银行存款` / `2001 预收账款` / `2203 应付商户` / `6001 手续费` / `6602 差错损失`
- 每笔业务生成一张借贷相等的凭证；`GET /api/finance/trial-balance` 返回各科目借方/贷方发生额，页面底部给出"借方合计 / 贷方合计 / 差额"，判据是**全部科目借方合计 = 贷方合计**（实测 8862.00 = 8862.00，差额 0.00；单科目净额不为 0 属正常，它表示该科目的余额方向）
- 对账：`POST /api/finance/recon/import`，body `{"channelCode":"WECHAT","bizDate":"2026-12-16"}`
  实测：5 万行耗时 4.8 秒，匹配率 **99.91%**，差错 67 笔（金额 17 / 状态 10 / 长款 20 / 短款 20）

## 7. 已知限制

- 终端签名属"终端设备"职责，浏览器拿不到密钥，因此 v1.1 的页面主扫会被 `401` 拒绝——这是预期行为，演示请用脚本。
- `signing_key.secret_cipher` 当前存明文（便于演示与审计），生产应改为 KMS / 信封加密。
- 并发验证为单机 10 并发，未做压测。