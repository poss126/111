#!/usr/bin/env bash
# ============================================================================
# S2 种子数据导入：把 s2_seed 库的数据搬进 card_vuln / card_fixed
#   金额单位 DECIMAL(元) * 100 -> BIGINT(分)；密钥按版本拆入 signing_key
#   导入后重算流水余额链，使末条 balance_after 等于卡余额
#
# 前置条件：
#   1. 六个容器已启动（docker compose up -d）
#   2. s2_seed 库已导入课程种子（seed.sql）
#   3. Flyway 已执行到 V3（后端启动即自动迁移）
#
# 用法（在 WSL 的 Ubuntu 里执行）：
#   cd /mnt/d/work/AGT02-S2-card && bash scripts/seed/import-s2-seed.sh
# ============================================================================
set -euo pipefail

cd "$(dirname "$0")/../.."

if [ -f .env ]; then
    set -a
    # shellcheck disable=SC1091
    . ./.env
    set +a
fi

CONTAINER="${MYSQL_CONTAINER:-agt02-s2-card-mysql-1}"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

run_sql() {
    local file="$1"
    docker cp "$file" "$CONTAINER:/tmp/_seed.sql" >/dev/null
    docker exec "$CONTAINER" sh -c \
        'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 < /tmp/_seed.sql'
}

for db in card_vuln card_fixed; do
    echo "========== [$db] 导入种子 =========="
    sed "s/__DB__/$db/g" scripts/seed/01-import-s2-seed.sql > "$TMP_DIR/import.sql"
    run_sql "$TMP_DIR/import.sql"

    echo "========== [$db] 重算流水余额链 =========="
    sed "s/__DB__/$db/g" scripts/seed/02-rebuild-balance.sql > "$TMP_DIR/rebuild.sql"
    run_sql "$TMP_DIR/rebuild.sql"

    echo "========== [$db] 校验 =========="
    cat > "$TMP_DIR/verify.sql" <<SQL
SELECT '$db' AS db,
       (SELECT COUNT(*) FROM $db.sys_user)        AS users,
       (SELECT COUNT(*) FROM $db.card_account)    AS cards,
       (SELECT COUNT(*) FROM $db.merchant)        AS merchants,
       (SELECT COUNT(*) FROM $db.terminal)        AS terminals,
       (SELECT COUNT(*) FROM $db.signing_key)     AS keys_cnt,
       (SELECT COUNT(*) FROM $db.card_transaction) AS txns;
SQL
    run_sql "$TMP_DIR/verify.sql" 2>/dev/null | tail -1
done

echo "全部完成。"