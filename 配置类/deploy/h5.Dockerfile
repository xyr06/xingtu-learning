FROM node:22-bookworm-slim@sha256:be979e5523c76fa4d5ca4ebd3099078f220aa47ec39c48ad5b5df9314debd6eb AS build
WORKDIR /src
COPY softwareCup_front/softwareCup_front/package*.json ./
RUN npm ci --no-audit --no-fund
COPY softwareCup_front/softwareCup_front/ ./
ENV VITE_API_BASE_URL=/api
RUN npm run build:h5

FROM nginx:stable-alpine@sha256:8eb04fe3b385090e9aa02961f77398ad09b6bf33ab07f6669a5bb7acce22c0d3
COPY 配置类/deploy/nginx-agent.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist/build/h5/ /usr/share/nginx/html/
