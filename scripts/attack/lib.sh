#!/usr/bin/env bash
# 攻防脚本公共函数：登录、取卡、读余额
# 用法： source ./lib.sh  然后 BASE / USER / PASS 可用

BASE="${BASE:-http://localhost:8080}"
USER="${USER_NAME:-demo}"
PASS="${USER_PASS:-demo123}"

json_get() { sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p" | head -1; }
json_num() { sed -n "s/.*\"$1\":\([-0-9]*\).*/\1/p" | head -1; }

login() {
  local u="${1:-$USER}" p="${2:-$PASS}" resp
  resp=$(curl -s -X POST "$BASE/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"$u\",\"password\":\"$p\"}")
  TOKEN=$(echo "$resp" | json_get token)
  if [ -z "$TOKEN" ]; then
    echo "登录失败：$resp" >&2
    exit 1
  fi
  echo "$TOKEN"
}

# 确保账号至少有一张 ACTIVE 卡，输出 cardNo
ensure_card() {
  local resp card
  resp=$(curl -s "$BASE/api/cards" -H "Authorization: Bearer $TOKEN")
  card=$(echo "$resp" | json_get cardNo)
  if [ -z "$card" ]; then
    resp=$(curl -s -X POST "$BASE/api/cards/open" -H "Authorization: Bearer $TOKEN" \
      -H "Content-Type: application/json" -d '{}')
    card=$(echo "$resp" | json_get cardNo)
  fi
  echo "$card"
}

balance_of() {
  curl -s "$BASE/api/cards/$1/balance" -H "Authorization: Bearer $TOKEN" | json_num balanceCent
}

# 给卡充值指定分（走正规下单 + 回调，金额一致，两版都能成功）
topup() {
  local card="$1" cent="$2" rno txn sign
  rno=$(curl -s -X POST "$BASE/api/recharge/orders" \
    -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d "{\"cardNo\":\"$card\",\"amountCent\":$cent,\"channelCode\":\"WECHAT\"}" | json_get rechargeNo)
  txn="TOPUP-$RANDOM"
  sign=$(sign_header_channel "WECHAT" "$rno" "$txn" "$cent" "SUCCESS")
  curl -s -X POST "$BASE/api/channel/notify/recharge" \
    -H "Content-Type: application/json" -H "X-Channel-Sign: $sign" \
    -d "{\"rechargeNo\":\"$rno\",\"channelTxnNo\":\"$txn\",\"amountCent\":$cent,\"status\":\"SUCCESS\",\"channelCode\":\"WECHAT\"}" >/dev/null
}

# 把余额垫到至少 $2 分（不够就补差额）
ensure_balance() {
  local card="$1" need="$2" cur diff
  cur=$(balance_of "$card")
  if [ "$cur" -lt "$need" ]; then
    diff=$((need - cur))
    topup "$card" "$diff"
  fi
}

yuan() { awk -v c="${1:-0}" 'BEGIN{printf "%.2f", c/100}'; }

hr() { echo "------------------------------------------------------------"; }

# ---- 以下仅供 fixed 版（8081）使用：模拟"合法终端/渠道"生成真实 HMAC 签名 ----
# 目的：绕开 V5 验签层，验证 V1/V2/V3/V4/V6 各自的修复也独立生效。
MYSQL_C="${MYSQL_C:-agt02-s2-card-mysql-1}"
case "$BASE" in
  *8081*) FIXED=1 ;;
  *)      FIXED=0 ;;
esac

get_secret() { # $1=schema $2=owner_type $3=owner_id $4=version  ($3 对 CHANNEL 传 api_key)
  local schema="$1" otype="$2" oid="$3" ver="$4" cond
  if [ "$otype" = "CHANNEL" ]; then
    cond="api_key='$oid'"
  else
    cond="owner_id=$oid"
  fi
  cat > /tmp/q_secret.sql <<EOF
select secret_cipher from $schema.signing_key where owner_type='$otype' and $cond and key_version='$ver' and status='ACTIVE' limit 1;
EOF
  docker cp /tmp/q_secret.sql "$MYSQL_C":/tmp/q_secret.sql >/dev/null 2>&1
  docker exec "$MYSQL_C" sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N < /tmp/q_secret.sql' 2>/dev/null | tr -d '\r'
}

hmac_hex() { # $1=secret $2=payload
  printf '%s' "$2" | openssl dgst -sha256 -hmac "$1" -r | awk '{print $1}'
}

# 渠道回调签名：canonical = channelCode|rechargeNo|channelTxnNo|amountCent|status
sign_channel() { # $1=channelCode $2=rechargeNo $3=channelTxnNo $4=amountCent $5=status
  local cc="$1" rno="$2" txn="$3" amt="$4" st="$5"
  local schema=card_fixed keyver=v2 secret t nonce canon sig
  case "$BASE" in *8080*) schema=card_vuln ;; esac
  # signing_key.api_key 直接存渠道编码（WECHAT/ALIPAY/UNIONPAY）
  secret=$(get_secret "$schema" CHANNEL "$cc" v2)
  t=$(date +%s)
  nonce=$(head -c 8 /dev/urandom | od -An -tx1 | tr -d ' \n')
  canon="$cc|$rno|$txn|$amt|$st|$t|$nonce"
  sig=$(hmac_hex "$secret" "$canon")
  echo "version=v2,t=$t,nonce=$nonce,v1=$sig"
}

channel_api_key() { # $1=channelCode -> api_key
  local schema=card_fixed
  case "$BASE" in *8080*) schema=card_vuln ;; esac
  cat > /tmp/q_ch.sql <<EOF
select api_key from $schema.pay_channel where channel_code='$1' limit 1;
EOF
  docker cp /tmp/q_ch.sql "$MYSQL_C":/tmp/q_ch.sql >/dev/null 2>&1
  docker exec "$MYSQL_C" sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N < /tmp/q_ch.sql' 2>/dev/null | tr -d '\r'
}

# 终端签名：canonical = merchantId|terminalNo|orderNo|amountCent
sign_terminal() { # $1=merchantId $2=terminalNo $3=orderNo $4=amountCent $5=terminalId
  local mid="$1" tno="$2" ono="$3" amt="$4" tid="$5"
  local schema=card_fixed secret t nonce canon sig
  case "$BASE" in *8080*) schema=card_vuln ;; esac
  secret=$(get_secret "$schema" TERMINAL "$tid" v2)
  t=$(date +%s)
  nonce=$(head -c 8 /dev/urandom | od -An -tx1 | tr -d ' \n')
  canon="$mid|$tno|$ono|$amt|$t|$nonce"
  sig=$(hmac_hex "$secret" "$canon")
  echo "version=v2,t=$t,nonce=$nonce,v1=$sig"
}

# 统一出口：vuln 返回伪造头，fixed 返回合法头
sign_header_terminal() { # $1=merchantId $2=terminalNo $3=orderNo $4=amountCent $5=terminalId
  if [ "$FIXED" = "1" ]; then sign_terminal "$@"; else echo "sign=x"; fi
}
sign_header_channel() { # $1=channelCode $2=rechargeNo $3=channelTxnNo $4=amountCent $5=status
  if [ "$FIXED" = "1" ]; then sign_channel "$@"; else echo "sign=x"; fi
}