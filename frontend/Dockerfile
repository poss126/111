FROM node:20-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm install --no-audit --no-fund --registry=https://registry.npmmirror.com
COPY . .
RUN npm run build

FROM nginx:alpine
# 构建时决定用哪份 nginx 配置：vuln 指向 8080，fixed 指向 8081
ARG NGINX_CONF=nginx-vuln.conf
COPY --from=build /app/dist /usr/share/nginx/html
COPY ${NGINX_CONF} /etc/nginx/conf.d/default.conf
EXPOSE 80