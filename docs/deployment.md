# 独立部署

部署者使用自己的数据库、API Key 和可选 OSS。公开分发只提供源码及配置模板，不包含作者的私有配置、云资源或业务数据。脚本、IDE 和 Maven 的配置入口统一为 `配置类/.env.agent.local`，默认 profile 为 `local`；具体启动步骤见 [README](../README.md)。

## 直接运行

准备 Java 17/21、Maven、Node.js 和本地 MySQL；复制 `配置类/.env.example` 为 `配置类/.env.agent.local`，填写数据库、JWT、两组模型及可选 OSS。运行根目录 `start-local.ps1` 会引导生成首次需要的内部密钥并启动前后端。

IDE 运行 `MultiAgentBackendApplication`，或在后端模块执行 `mvn spring-boot:run`，使用同一配置，无需设置额外 profile。前端可在其模块执行 `npm run dev:h5`，端口从同一私有文件读取。

## Docker Compose

需要 Docker Engine 与 Compose 插件。从项目根目录执行：

```powershell
Copy-Item ./配置类/.env.example ./配置类/.env.agent.local
# 填写 DB_USER、DB_PASSWORD、DB_ROOT_PASSWORD、JWT_SECRET 和所需服务。
# Docker 的 DB_USER 使用普通账号，不要填写 root。
docker compose --env-file ./配置类/.env.agent.local -f ./配置类/compose.agent.yaml up -d --build --wait
docker compose --env-file ./配置类/.env.agent.local -f ./配置类/compose.agent.yaml ps
```

后台只读挂载同一私有文件。容器内部仅把数据库主机改为 `db`、端口改为 `3306`，后端内部监听 `8080`；这些是容器网络地址转换，不是另一套私有配置。H5 默认由 `127.0.0.1:19292` 提供，`/api` 反向代理到后端。文件保存在持久卷，OSS 使用部署者自行填写的配置。

只启动 MySQL 容器时：

```powershell
docker compose --env-file ./配置类/.env.agent.local -f ./配置类/compose.yaml up -d --wait
```

直接运行后端时，`DB_HOST=127.0.0.1`、`DB_PORT` 填宿主机映射端口；不要同时在同一端口启动已有 MySQL 与数据库容器。

停止服务：

```powershell
docker compose --env-file ./配置类/.env.agent.local -f ./配置类/compose.agent.yaml down
```

正常停止不要附加删除卷的参数，避免丢失数据库和上传资料。对外部署前配置域名、HTTPS、数据库访问限制和持久备份；私有 Key 不进入前端、Git 或镜像。

## 文件与数据

本地相对上传路径统一基于项目根目录解析。启用 OSS 不会自动迁移本地文件，也不会重写数据库已有链接。应同时备份数据库、上传目录和私有配置；公开的源码包不包含这些内容。

## 测试与旧配置

`demo`、`test` 等 profile 仅用于已有自动化测试的隔离；日常本地运行和独立部署均按上述同一入口配置。旧 `.env` 的迁移备份位于 `配置类/private-backup/`，不再自动读取，也不得分发。

本机无 Docker 时，只能验证 YAML、构建路径和私有文件排除规则；不能将这些检查记作容器部署实测。
