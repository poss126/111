#!/usr/bin/env bash
# 一键跑完 V1–V6，输出落盘到 results/attack-<tag>-final.txt
# 用法：
#   BASE=http://localhost:8080 bash run-all.sh vuln
#   BASE=http://localhost:8081 bash run-all.sh fixed
set -u
cd "$(dirname "$0")" || exit 1

BASE_URL="${BASE:-http://localhost:8080}"
TAG="${1:-vuln}"
OUT="../../results/attack-${TAG}-final.txt"
mkdir -p ../../results

{
  echo "############ 攻防回归：${TAG} ############"
  echo "BASE=${BASE_URL}  时间=$(date '+%F %T')"
  echo
  for s in v1-amount-tamper v2-negative v3-replay v4-concurrent v5-signature v6-refund-recon; do
    BASE="${BASE_URL}" bash "./${s}.sh"
    echo
    echo
  done
} > "${OUT}" 2>&1

echo "结果已保存：${OUT}"