# 构建上下文是仓库根目录（要用 functions/vendor 里的协议规则）：
#   docker build -f server/Dockerfile -t lulu-pair .
# 保持 src 与 vendor 的相对位置（src 里 import 的是 ../../functions/vendor）。
FROM node:24-alpine

WORKDIR /app

COPY server/package.json server/package-lock.json ./
RUN npm ci --omit=dev

COPY server/src ./server/src
COPY functions/vendor ./functions/vendor

ENV LULU_DB=/data/lulu.db PORT=8787
VOLUME /data
EXPOSE 8787
CMD ["node", "server/src/main.js"]
