# 部署

## 不接入 OSS

准备 Java 17/21、Maven 3.9+、Node.js 22.12+ 和 MySQL 8.0+。创建数据库和应用账号，复制 `config/.env.example` 为 `config/.env.agent.local`，填写数据库及模型配置，设置：

```dotenv
OSS_ENABLED=false
UPLOAD_DIR=./uploads-local
```

Windows 一键启动：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File ./start-local.ps1
```

默认 H5 地址为 `http://127.0.0.1:19292`，后端地址为 `http://127.0.0.1:19280`。数据库表在启动时初始化。

### IDE、Maven 与热更新

先运行一次一键启动以生成内部密钥，或在配置中填写有效的 `JWT_SECRET` 和 `AGENT_CREDENTIAL_MASTER_KEY`。IDE 运行 `MultiAgentBackendApplication`。

Maven 启动后端：

```powershell
cd backend
./mvnw.cmd spring-boot:run
```

Linux/macOS 使用 `./mvnw spring-boot:run`，或使用已安装的 `mvn spring-boot:run`。

另一个终端启动前端：

```shell
cd frontend
npm ci
npm run dev:h5
```

所有入口默认读取 `config/.env.agent.local`。前端通过 `/api` 代理后端；避免多个实例占用相同端口。

### Docker Compose

安装 Docker Engine 与 Compose 插件。复制配置模板，填写 `DB_USER`、`DB_PASSWORD`、`DB_ROOT_PASSWORD`、`JWT_SECRET`、`AGENT_CREDENTIAL_MASTER_KEY` 和模型配置。数据库用户使用普通账号。

`JWT_SECRET` 使用足够长的随机字符串；`AGENT_CREDENTIAL_MASTER_KEY` 使用 32 字节随机数的 Base64。Windows 可运行一键启动生成这两项；Linux 可分别使用 `openssl rand -hex 32` 和 `openssl rand -base64 32` 生成。

从项目根目录执行：

```shell
docker compose --env-file ./config/.env.agent.local -f ./config/compose.agent.yaml up -d --build --wait
docker compose --env-file ./config/.env.agent.local -f ./config/compose.agent.yaml ps
```

H5 默认监听 `127.0.0.1:19292`，通过 `/api` 访问后端；数据库和上传目录使用持久卷。需要外网访问时，在前方配置域名和 HTTPS 反向代理。

停止服务，保留数据卷：

```shell
docker compose --env-file ./config/.env.agent.local -f ./config/compose.agent.yaml down
```

## 接入 OSS

应用启动方式与上述步骤相同，仅需启用并填写 OSS 配置。

### 云端准备

创建 Bucket，确认地域及 Endpoint；创建 RAM 凭据并授予所需 Bucket 的对象上传、读取和删除权限。需要页面直接读取的图片对象应具备相应读取权限或可访问的资源域名。权限配置见 [阿里云 OSS 访问控制](https://www.alibabacloud.com/help/en/oss/user-guide/permissions-and-access-control-overview)。

### 配置

在 `config/.env.agent.local` 中填写：

```dotenv
OSS_ENABLED=true
OSS_BUCKET_NAME=your-bucket-name
OSS_ENDPOINT=oss-cn-hangzhou.aliyuncs.com
OSS_PUBLIC_DOMAIN=
OSS_ACCESS_KEY_ID=
OSS_ACCESS_KEY_SECRET=
```

- `OSS_ENDPOINT`：Bucket 地域对应的服务主机名，不含协议、桶名前缀或路径。
- `OSS_PUBLIC_DOMAIN`：可选资源访问主机名，不含协议或路径。留空时返回 Bucket 默认域名的 URL。
- AccessKey ID 和 Secret：供后端请求使用，不填写到前端配置中。

当前上传实现使用 `https://<bucket>.<endpoint>`，`OSS_PUBLIC_DOMAIN` 仅控制返回的资源链接。如果账户策略要求通过自定义域名上传，需先适配上传入口，单独填写访问域名不能改变上传请求。地域及账户的域名要求见 [阿里云上传说明](https://www.alibabacloud.com/help/en/oss/user-guide/simple-upload)。

### 启动与验证

保存配置后重启服务；Docker 使用 `docker compose --env-file ./config/.env.agent.local -f ./config/compose.agent.yaml up -d --force-recreate`。

上传一张图片或头像，确认 Bucket 中产生对应对象，页面能够加载返回的链接，并验证删除操作。连接失败时核对 Endpoint、凭据和 Bucket 权限。

启用 OSS 不会自动迁移已有文件。私有原文资料仍在后端本地持久化并通过账号鉴权访问，上传目录不能因启用 OSS 而删除。

## 数据持久化

直接运行时，`UPLOAD_DIR` 的相对路径以项目根目录解析。容器运行时使用上传持久卷。备份应包含数据库、上传目录和运行配置；已有加密数据需要保留对应的内部加密密钥。

## 本机运行观测

需要运行指标时，可在现有 Spring 配置 profile 后加入 `observability`，例如 `local,observability`。Actuator 本机默认地址为 `127.0.0.1:9091`，端口由 `AGENT_METRICS_PORT` 设置。`/actuator/metrics` 列出可用指标，`agent.run.attempt` 统计 Worker 尝试及结果，`agent.model.request` 统计 DeepSeek HTTP 调用及结果，`agent.model.tokens` 统计供应商返回的用量。

单次任务通过运行详情和时间线核对状态、阶段、首阶段时间和重试次数。打开结构化日志后可通过 `runId` 关联 Worker 记录。日志与模型诊断的内容边界见[权限与数据边界](security-and-data-boundaries.md)。

## Linux 中文笔记导出

通过 Spring Boot 参数 `--agent.v2.note-font=/opt/xingtu/fonts/chinese.ttf` 指定后端进程可读取、允许嵌入 PDF 且覆盖所需字符的 TrueType 文件。容器部署须将文件只读挂载到对应的容器内路径。请用含中文、数学负号和实际课程用字的笔记验证导出。H5 网页字体不会自动安装到后端。自动测试使用仓库内的 TrueType 字体，覆盖范围有限。
