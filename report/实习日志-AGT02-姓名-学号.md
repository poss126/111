# 实习日志

> 组号：AGT02　题号：S2　题目：校园一卡通充值与消费平台　姓名：（待填）　学号：（待填）　组内角色：单人完成（兼任甲乙）

> 说明：本次实习为单人独立完成，日志按"阶段"记录而非按人拆分；每个阶段均含**重点问题分析**与**AI 使用情况**两项，共 7 次，满足 ≥5 次的要求。

## 日志 1（D1–D2：环境搭建，2026-12-19 ~ 2026-12-20）

- **今日完成**：
  - 通读指导书与 S2 任务书，确定做"校园一卡通充值与消费平台"，明确 13 项交付物与 V1–V6 方向；
  - 装 Git（2.56.1）、JDK 21（`D:\Java\jdk-21.0.13.1+2`）、WSL2 + Ubuntu 24.04.5、Docker Engine 29.1.3 + Compose 2.40.3；
  - `docker run hello-world` 通过，`java -version`、`mvn -v` 正常。
- **重点问题分析**：
  - **问题**：`winget install Git` 全程卡在"正在从 github.com 下载 71.8 MB"，30 分钟不动。
    **原因**：宿主到 github.com 的连接被重置（`curl -I https://github.com` 返回 HTTP 000）。
    **处理**：改用华为云镜像下载 Git 安装包；JDK 改走清华镜像 zip 解压到 `D:\Java`，手工配 `JAVA_HOME` 与 `Path`。
    **验证**：`git --version` → `2.56.1.windows.2`；`java -version` → `21.0.13`；`$env:JAVA_HOME` 正确。
  - **问题**：`dism` 启用 WSL 与虚拟机平台均 100% 成功，重启后 `wsl --status` 仍报"未安装 WSL"。
    **原因**：Microsoft Store 版 WSL 的 MSIX 包下载失败（CDN 18 KB/s），系统组件虽启用但发行版未落地。
    **处理**：改用 `ubuntu-base` 根文件系统手工导入（`wsl --import`），再补 `ca-certificates`、`systemd`。
    **验证**：`wsl -d Ubuntu -u root -- cat /etc/os-release` → Ubuntu 24.04.5 LTS。
- **AI 使用情况**：Doubao；用途为根据报错给出镜像源与替代安装路径；采纳程度：仅参考（镜像地址逐个实测后采用华为云）；人工验证：每条命令都在本机跑通才继续；对应 `docs/ai-usage.md` 第 9 条。

## 日志 2（D3：容器与项目落地，2026-12-20）

- **今日完成**：
  - 解决 Docker 镜像拉取：唯一可用加速器 `https://docker.1ms.run`（轩辕、DaoCloud、1panel 均 TLS 劫持）；
  - 克隆课程仓库到 `D:\work\DidaSx`，复制 `03-脚手架` 为 `D:\work\AGT02-S2-card`；
  - 改 5 处配置（库名、端口、网络别名、前端拆分、compose name），写 `.env`；
  - Maven 加阿里云镜像、npm 加 npmmirror。
- **重点问题分析**：
  - **问题**：`docker pull mysql:8.0` 反复 `TLS handshake timeout`。
    **原因**：默认 registry 与三个第三方加速器均不可达。
    **处理**：在 `/etc/docker/daemon.json` 只保留 `docker.1ms.run` 一个 mirror，重启 dockerd。
    **验证**：`docker pull mysql:8.0` 约 90 秒完成；`docker images` 可见 6 个基础镜像。
  - **问题**：容器每 25–60 秒整体重建，`docker ps` 全是 `Up 2 seconds`，接口随机 502。
    **原因**：`journalctl -u docker` 显示周期性 `Stopping docker.service`；启动项里同时有 Docker Desktop 与 `WSL-Ubuntu-KeepAlive`，两者争抢；且 WSL2 默认 `vmIdleTimeout=60s`，无常驻终端就回收发行版。
    **处理**：`Stop-Process` 结束全部 Docker Desktop 进程并取消其自启；用 `wsl -d Ubuntu -u root --exec sleep infinity` 保活。
    **验证**：连续观察 90 秒 `dockerd` 无重启，6 个容器稳定 `Up`。
- **AI 使用情况**：Doubao；用途为分析"容器被反复重建"的可能原因；采纳程度：部分（AI 首猜内存 OOM，实际用 `docker inspect` 排除 `OOMKilled=false` 后转向 systemd 日志）；人工验证：`journalctl`、`Get-CimInstance Win32_StartupCommand`；对应 `docs/ai-usage.md` 第 9 条。

## 日志 3（D4：需求与设计文档，2026-12-21）

- **今日完成**：
  - 设计 16 张表（比预估多 `signing_key`、`audit_log`），全部金额列 `BIGINT` 存分；
  - 写 `V3__s2_schema.sql`、`V4__add_opening_balance.sql`，两库各 17 表；
  - 写 `docs/01-需求分析.md`、`02-概要设计.md`、`03-详细设计.md`、`04-测试计划与记录.md`。
- **重点问题分析**：
  - **问题**：种子流水与账户余额全部不平（随机生成），无法做"余额 = 期初 + 流水净额"校验。
    **原因**：种子数据的 `balance_after_cent` 是随机数，不构成链。
    **处理**：加 `opening_balance_cent`，先回填"期初 = 当前余额 − 流水净额"，再用 MySQL 8 窗口函数按时间重算 `balance_after_cent`。
    **验证**：末条余额≠账户余额 **0 张**、流水链断裂 **0 笔**、恒等式差异 **0 张**；期初为正 1775 张、**为负 225 张**（种子本身矛盾，报告如实记录为"期初已透支"）。
  - **决策**：数据库层**故意不加** `CHECK (balance_cent >= 0)`。理由：加了约束 V2 负数漏洞就打不出来。该决策已写入《漏洞设计文档》V2 与《详细设计》§4，避免被当成疏漏。
- **AI 使用情况**：Doubao；用途为按模板生成四份文档骨架；采纳程度：部分（结构采纳，业务事实全部按要求逐条核对代码）；人工验证：表结构对照 `information_schema`，接口对照 `grep` 结果；对应 `docs/ai-usage.md` 第 1、2、3 条。

## 日志 4（D5–D6：后端实现与构建地狱，2026-12-21）

- **今日完成**：
  - 写完 16 实体 / 16 Mapper / 6 个业务模块 / 26 个接口；
  - 构建成功，两版后端 `Started App`；
  - 前端 5 个页面（Layout/Cards/Merchant/Finance/Admin）完成，镜像重建后 8000/81 均 200。
- **重点问题分析**：
  - **问题**：`docker compose build` 卡在 `RUN mvn -DskipTests dependency:go-offline || true`，40 分钟无进展。
    **原因（三层）**：① 日志被 `--progress` 的富文本吞了，改用 `--progress=plain` 落盘才看到实际在走 `repo.maven.apache.org`（6 KB/s）；② `COPY maven-settings.xml /root/.m2/settings.xml` 与 `RUN --mount=type=cache,target=/root/.m2` **同路径互相遮蔽**，settings 从未生效；③ `go-offline` 会额外解析全部插件，失败又被 `|| true` 吞掉。
    **处理**：settings 改到 `/build/settings.xml` 并用 `mvn -s`；去掉 `go-offline`。
    **验证**：首次构建 **8 分钟**，此后改代码重建 **7 秒**（cache mount 命中）。
  - **问题**：启动报 `No qualifying bean of type 'MerchantMapper'`。
    **原因**：`@MapperScan("com.agtxx.app.module.auth.mapper")` 只扫旧包。
    **处理**：改为 `com.agtxx.app.domain.mapper`。
    **验证**：两版日志均出现 `Started App in ... seconds`。
- **AI 使用情况**：Doubao；用途为解读 Maven 日志、判断遮蔽原因；采纳程度：部分（遮蔽问题是按"两个路径相同"自己推断后验证）；人工验证：构建时间对比、`docker compose logs`；对应 `docs/ai-usage.md` 第 9 条。

## 日志 5（D7：漏洞植入与自测打穿，2026-12-22 上午）

- **今日完成**：
  - 按任务书 §5 清单实现 V1–V6，17 处 `fix.on("Vn")` 开关；
  - 写 6 个攻击脚本 + `lib.sh`（登录、垫余额、生成合法签名）；
  - vuln 版 6 个漏洞全部自测打穿，输出落 `results/attack-vuln-final.txt`。
- **重点问题分析**：
  - **问题一**：`CardService.requireOwned` 原本两版都校验，等于 V1 越权不存在。
    **原因**：把"越权"错记成 V1（任务书里 V1 是金额篡改）。
    **处理**：核对任务书 §5.1 后，把归属校验挂到 V6（同属越权根因），并加注释说明。
  - **问题二**：V2 打不出来，`VoucherService.postVoucher` 的 `if (debit != credit || debit <= 0)` 在记账层把负数挡了。
    **原因**：记账层顺手做了业务校验。
    **处理**：只保留 `debit != credit`，注释写明"金额符号交给业务层 V2 开关判断"。
  - **问题三**：V4 用 `updateById` 覆盖写时，10 并发后余额停在 0 而不是负数。
    **原因**：覆盖写把别人的扣减结果盖掉了。
    **处理**：改为 `setSql("balance_cent = balance_cent - " + amount)` 的无条件递减。
    **验证**：vuln 版 10 并发成功 7–10 笔，余额 **-600 ~ -900**；fixed 版 1 笔成功、余额 0.00。
  - **问题四**：种子角色 `CARD_HOLDER` 与代码 `STUDENT` 不一致，登录后业务接口全 403。
    **处理**：`AuthService.splitRoles` 增加 `CARD_HOLDER→STUDENT`，ADMIN 自动追加 STUDENT/MERCHANT/FINANCE。
- **AI 使用情况**：Doubao；用途为生成攻击脚本骨架与并发压测思路；采纳程度：部分（脚本增加 `ensure_balance` 与 fixed 自动签名，是我在跑失败后自己补的）；人工验证：`results/*.txt` 逐条核对余额变化；对应 `docs/ai-usage.md` 第 8 条。

## 日志 6（D8–D9：修复与回归，2026-12-22 下午）

- **今日完成**：
  - fixed 版六个漏洞全部拦截，输出落 `results/attack-fixed-final.txt`；
  - 写 `docs/fix-report.md`（含 5 条安全编码规范增补）、`docs/attack-record.md`、`docs/vuln-design.md`；
  - 对账链路跑通：`finance1` 导入 2026-12-16，5 万行 **4.8 秒**、匹配率 **99.91%**、差错 67 笔（金额 17 / 状态 10 / 长款 20 / 短款 20），与 `recon_manifest.json` 完全一致。
- **重点问题分析**：
  - **问题**：fixed 版一开始所有攻击都返回 401，看不出 V1/V3/V4/V6 的修复效果。
    **原因**：V5 修好之后验签层把请求全挡住了。
    **处理**：在 `lib.sh` 增加 `sign_channel` / `sign_terminal`，从 `signing_key` 读真实密钥，用 `openssl dgst -sha256 -hmac` 生成合法签名头。
    **验证**：fixed 版 V1 返回 409（说明已穿过验签层到业务层）、V3 只 1 次入账、V4 只 1 笔成功。
  - **问题**：签名首测报"签名不匹配"。
    **原因**：`channel_api_key()` 查了不存在的 `pay_channel.api_key` 列（该表只有 id/channel_code/name/status/created_at），返回空密钥。
    **处理**：改为直接用渠道编码作为 `api_key`，并补 3 条 v2 ACTIVE 的 CHANNEL 密钥记录。
    **验证**：V1 fixed 正确返回 409。
- **AI 使用情况**：Doubao；用途为组织修复报告结构、整理同类排查 grep 关键词；采纳程度：部分（diff 全部替换为仓库真实代码）；人工验证：`grep -n "fix.on("` 17 处、回归输出逐条比对；对应 `docs/ai-usage.md` 第 6、5 条。

## 日志 7（D10：前端修缺、文档收尾与交付，2026-12-22 晚）

- **今日完成**：
  - 修前端两处字段名不匹配（`merchantName→name`、`channelCount/internalCount→totalCount/matchedCount`）并重建镜像；
  - 写完 `README.md`（端口/账号/漏洞开关/脚本用法/已知限制）、`docs/ai-usage.md`、`docs/10-靶标说明.md`；
  - 全部代码与文档提交并推送 `https://github.com/poss126/111`（提交 `01b1a8a`）。
- **重点问题分析**：
  - **问题**：财务页面"渠道笔数/内部匹配"两列空白，但数据明明存在。
    **原因**：前端 prop 写的是 `channelCount/internalCount`，后端 `ReconService` 返回 `totalCount/matchedCount`（实体字段也是 `totalCount`）。
    **处理**：改 2 个 prop + 1 处提示文案，`docker compose build frontend-vuln frontend-fixed` 重建（约 10 秒）。
    **验证**：页面两列显示 50000 / 49953，批次号 `B202612220305035046001` 可见。
  - **遗留**：交叉互攻未做（单人）、演示视频未录、报告中的姓名学号待填。
- **AI 使用情况**：Doubao；用途为整理 README 与最终交付清单；采纳程度：部分；人工验证：页面实际打开确认渲染、`git push` 成功、`git ls-files` 确认 `.env` 未被跟踪；对应 `docs/ai-usage.md` 第 7、4 条。

## 自我小结

- 最大的收获不是"写出了 6 个漏洞"，而是发现**漏洞往往出现在两个层都以为对方会校验的地方**：V2 是 Service 与记账层都放行；V4 是 Java 判断与 SQL 写入分离；V6 是 Controller 以为 Service 会校验、Service 以为注解会拦截。
- 第二点收获是构建与环境的耗时远超写代码：真正卡住进度的是镜像源、WSL 回收、Maven 遮蔽这类"与业务无关"的问题，解决它们靠的是**看日志原文**（`--progress=plain`、`journalctl`、`docker inspect`），不是猜。
- 若重做：会先把"金额符号、幂等键、并发条件"三条做成公共断言，再写业务代码，避免 6 个入口各写一遍。