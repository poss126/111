# AGTxx-Sx｜安全编程实践脚手架

> 本目录是《03-脚手架模板》对应的可运行骨架：同一套业务代码，通过 `--profile vuln` / `--profile fixed` 切换修复开关与数据库，不维护两份无关代码。
> 版本：v1.1（与指导书 v1.1、学生文档模板对齐）

## 1. 系统简介

- 后端：Spring Boot 3.3.5 + Java 17 + Spring Security + MyBatis-Plus 3.5.9 + Flyway + MySQL 8，JWT 鉴权。
- 前端：Vue 3 + Vite 6 + Element Plus + axios，nginx 容器内代理 `/api` 到 `http://backend:8080`。
- 基础设施：MySQL（双库）、Redis、MinIO（按需保留）。
- 自带示例：`sys_user` 表、`demo` 账号、登录/当前用户/演示接口，用来确认 D1 环境跑通；业务模块按题目任务书在 `backend/src/main/java/com/agtxx/app/module/` 下新增。

## 2. 一键启动（D1 必做）

```bash
cp .env.example .env
# 修改 .env 中 MYSQL_ROOT_PASSWORD、JWT_SECRET（至少 32 字符）
docker compose --profile vuln up -d --build
curl -s http://localhost:8080/actuator/health      # 期望 {"status":"UP"}
```

浏览器打开 `http://localhost`，使用演示账号登录：

| 账号 | 密码 | 角色 | 说明 |
|---|---|---|---|
| `demo` | `demo123` | `ADMIN,USER` | 通用演示账号，按题目替换为任务书要求的角色与账号表 |

## 3. 切换 fixed 版

```bash
docker compose --profile vuln down          # 不要加 -v，否则清空数据卷
docker compose --profile fixed up -d --build
curl -s http://localhost:8080/actuator/health
```

- vuln 后端连 `app_vuln`，`application-vuln.yml` 中 `security.fix.v1..v6=false`。
- fixed 后端连 `app_fixed`，`application-fixed.yml` 中 `security.fix.v1..v6=true`。
- 两个后端在网络中都有别名 `backend`，前端 nginx 无需改动。
- 一个 profile 运行的 MySQL 数据卷由两个库共享；切换 profile 不会删除数据。

## 4. 端口与数据

| 服务 | 地址/端口 | 说明 |
|---|---|---|
| 前端 | http://localhost:80 | 构建后 nginx |
| 后端 | http://localhost:8080 | `/api/**`、`/actuator/health` |
| MySQL | 容器内 `mysql:3306` | 库 `app_vuln` / `app_fixed`，账号 root |
| Redis | 容器内 `redis:6379` | 按题目启用 |
| MinIO | http://localhost:9000 / 9001 | 默认 minioadmin/minioadmin，按题目启用 |

初始数据由 Flyway 在各自后端启动时执行 `backend/src/main/resources/db/migration/` 下的脚本：

- `V1__init.sql`：`sys_user` 表；
- `V2__seed.sql`：演示账号 `demo`（BCrypt 哈希）。

需要重置时：`docker compose down -v` 后再 `up`（会删除数据卷）。

## 5. 目录说明

```
├── README.md
├── docker-compose.yml        # profiles: vuln / fixed
├── .env.example              # 敏感配置模板（禁止提交 .env）
├── .gitignore
├── docs/                     # 学生文档模板（需求/概要/详细/测试/漏洞设计/攻防/修复/AI记录）
├── report/                   # 个人实验报告、实习日志、答辩PPT、运行录屏、video-link.txt
├── backend/                  # Spring Boot 后端
├── frontend/                 # Vue 3 前端
├── seed/init/00-databases.sql# 建 app_vuln、app_fixed 两个库
└── scripts/                  # gen-certs.sh、attack-v1.sh、load-test.js
```

## 6. 漏洞植入与修复开关约定

- 漏洞植入点统一注释：`// VULN-Vn: ...`，并用 `FixSwitch` 在根因层分叉（vuln 关闭修复，fixed 打开修复）。
- 结构性差异（换算法、换 Bean）可用 `@Profile("vuln")` / `@Profile("fixed")`，但必须集中在少数类里并在《详细设计》§7 说明。
- 当前脚手架已定义 `security.fix.v1..v6` 六个开关和 `FixSwitch.on("Vn")`，示例业务尚未使用；按题目 V1–V6 清单逐一实现。
- 数据权限（归属/租户条件）必须落到 Service/Mapper，不能只靠前端隐藏按钮。

## 7. 已包含的示例接口

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| POST | `/api/auth/login` | 公开 | 请求 `{"username":"demo","password":"demo123"}`，返回 token 与用户信息 |
| GET | `/api/auth/me` | 需登录 | 返回当前用户 id/username/roles/tenantId |
| GET | `/api/demo/whoami` | 需登录 | 演示受保护接口 |
| GET | `/actuator/health` | 公开 | 健康检查 |

JWT 默认 8 小时过期，密钥来自 `JWT_SECRET`；校验签名、过期时间、`iss` 与 `aud`。

## 8. 已知限制

- 脚手架只含通用认证和演示接口，不包含 S1–S12 各题业务功能、漏洞实现和前端页面。
- Redis/MinIO 服务仅给出 compose 定义，业务代码中尚未接入。
- `scripts/gen-certs.sh` 生成的 CA/客户端证书示例仅用于开发演示；CA 私钥不得提交仓库。
- 本机 Docker 需支持 `docker compose` v2；镜像版本请以 D0 内网缓存为准，不要把 `latest` 写进最终提交。

## 9. 提交前自检

```bash
bash scripts/attack-v1.sh          # 需先设置 BASE/TOKEN_OTHER；fixed 版期望 403/404
git status                         # 确认 .env、私钥、target、node_modules 未被跟踪
git tag -a v1.0-vuln -m "D7 封版"  # D7 18:00 前
git tag -a v1.1-fixed -m "D10 修复" # D10 12:00 前
ls docs/ report/                   # 13 项交付物自检
```
