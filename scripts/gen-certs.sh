#!/usr/bin/env bash
set -euo pipefail
mkdir -p certs && cd certs

# 根 CA（生成一次；CA 私钥只在教师/封存环节保留，不提交仓库）
openssl genrsa -out ca.key 4096
openssl req -x509 -new -nodes -key ca.key -sha256 -days 365 -out ca.crt -subj "/CN=AGTxx-Lab-CA"

# 服务端证书（SAN 含 localhost/127.0.0.1）
openssl genrsa -out server.key 2048
openssl req -new -key server.key -out server.csr -subj "/CN=localhost"
printf "subjectAltName=DNS:localhost,IP:127.0.0.1\nbasicConstraints=CA:FALSE\nkeyUsage=digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\n" > server.ext
openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial -out server.crt -days 365 -sha256 -extfile server.ext

# 客户端证书（S1：学生/考点终端；S3：校外合作者；S12：设备）
openssl genrsa -out client.key 2048
openssl req -new -key client.key -out client.csr -subj "/CN=client-001"
printf "basicConstraints=CA:FALSE\nkeyUsage=digitalSignature\nextendedKeyUsage=clientAuth\n" > client.ext
openssl x509 -req -in client.csr -CA ca.crt -CAkey ca.key -CAcreateserial -out client.crt -days 365 -sha256 -extfile client.ext
