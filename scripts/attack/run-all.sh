#!/usr/bin/env bash
# 一键跑完 V1–V6，输出同时落盘到 results/
# 用法：
#   BASE=http://localhost:8080 bash run-all.sh vuln
#   BASE=http://localhost:8081 bash run-all.sh fixed
set -u
cd "$(dirname "$0")" || exit 1
TAG="${1:-vuln}"
OUT="../../results/attack-$TAG-$(date +%Y%m%d-%H%M%S).txt"
mkdir -p ../../results

{
  echo "############ 攻防回归：$TAG ############"
  echo "BASE=$BASE  时间=$(date '+%F %T')"
  echo
  for s in v1-amount-tamper.sh v2-negative.sh v3-replay.sh v4-concurrent.sh v5-signature.sh v6-refund-recon.sh; do
    . ./lib.sh >/dev/null 2>&1
    bash "./$s"
    echo
    echo
  done
} 2>&1 | tee "$OUT"

echo "结果已保存：$OUT"