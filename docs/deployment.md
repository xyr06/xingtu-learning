# 原生学习 Agent 本地部署

## Compose

使用带 Compose 插件的 Docker。`compose.agent.yaml` 启动 MySQL 8.4、Java 17 后端和 H5 静态站点。H5 和 API 共用一个站点地址，浏览器通过 `/api` 访问后端。流式事件关闭代理响应缓冲。容器之间使用 Compose 网络，宿主机默认仅在回环地址暴露 H5 端口。[Compose 服务依赖](https://docs.docker.com/reference/compose-file/services/) · [Nginx 代理缓冲](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_buffering)

候选版的 Compose、Dockerfile 和 CI 固定了 Docker Hub 官方镜像的 OCI 摘要。当前五个镜像清单共同提供 `linux/amd64`。Docker 空库冒烟需在相应平台执行，并记录固定摘要及验证结果。[Docker 官方镜像](https://hub.docker.com/search?image_filter=official)

复制根目录 `.env.example` 为 `.env.agent`，填写数据库普通账号密码、数据库 root 密码和随机 JWT 密钥。两种数据库密码应互不相同。`DEEPSEEK_API_KEY` 由部署环境注入（`--env-file`、平台环境变量或服务端私有配置文件）；本机一键启动（`start-local.ps1`）**不把 Key 落盘**，而且**只把 Key 交给 java 后端进程**：启动器取值后立刻清空自身进程环境，只在拉起 java 的那一瞬间短暂放回并立即删除，构建（mvn/npm）、数据库客户端、H5 node、重启与失败清理都继承不到 Key（`-ServerApiKey` 明文命令行入口已在 D13 停用，传入会被拒绝）。首次启动时可将 `DEEPSEEK_API_KEY` 留空，注册、原创练习及规划会正常运行，课程问答会明确提示需要模型。需要运行答疑时，在该文件或平台环境变量中填入自己的 Key（Compose 从 `.env.agent` 读取）。

```powershell
Copy-Item .env.example .env.agent
# 在本地编辑 .env.agent 后运行
docker compose --env-file .env.agent -f compose.agent.yaml up -d --build --wait
docker compose --env-file .env.agent -f compose.agent.yaml ps
```

在本机打开 `http://127.0.0.1:8090`。修改 `AGENT_H5_PORT` 可选择其他回环端口。Compose 按数据库可连接、应用就绪、页面可访问的顺序等待。移除容器时保留数据库和上传卷；备份时同时保存两个卷。调试 SSE 时检查浏览器访问的 `/api/agent/runs/{id}/events` 响应。

```powershell
docker compose --env-file .env.agent -f compose.agent.yaml down
```

## 开发期引擎切换

`AGENT_ENGINE` 默认是 `native`。在环境变量或 `.env.agent` 设为 `legacy` 后重启后端，星图显示旧版对话入口，新原生任务暂停受理。旧版需要自己的讯飞 Key、Secret 和对应 flow ID。Compose 部署修改配置后重新执行上面的 `up` 命令。

原生模式从学习 Agent 工作台受理新任务。旧聊天接口仍可接收明确指定公开课程的原生课程答疑请求。原生部署会拦截旧版路由、画像、路径和每日计划操作，并在调用层禁用讯飞工作流。拍照答疑和已有聊天资料查询仍可使用。

切换到旧版后，「原生运行记录」可继续处理已有原生任务。相同的创建请求可重放，追问、执行事件、草稿和确认仍使用原来的运行。旧版待补充事件可在旧版模式继续使用。切回原生后，旧记录和已经生成的草稿可查看，旧事件续办需重新启用旧版。

使用专用的测试库和已打包的 Java 17 JAR，可执行进程切换检查。将 `DEMO_DB_URL`、`DEMO_DB_USERNAME` 和 `DEMO_DB_PASSWORD` 指向该测试库。脚本启动三个本机后端实例和一个讯飞协议的 HTTP 替身。

```powershell
node evals/runners/verify-agent-engine-switch.mjs softwareCup_backend/multi-agent-backend/target/multi-agent-backend-0.0.1-SNAPSHOT.jar
```

## 纯净启动检查

```powershell
./scripts/smoke-clean-install.ps1
```

脚本生成独立 Compose 项目和临时测试凭据，校验 H5、注册登录、私人题集隔离、客观题评分、原生规划、模型未配置状态和 30 次 SSE 首阶段耗时。执行完删除该次检查创建的卷。基础本机运行可沿用仓库的 `compose.yaml` 数据库以及 README 的 Java、Node 启动方式。

首轮证据应分别记录镜像与依赖下载耗时、复用本地缓存的启动时间、首次业务演示时间。当前 Windows 本机已使用独立的 MySQL 8.4.13 与 Nginx 1.30.8 验证空库，Linux 容器端到端需要在 CI 或具备 Docker 的机器完成。[Windows 空库数据](../evals/reports/m7-clean-archive-win84-v1.json)

在 Windows 原生环境复跑时，按 README 构建 Java 和 H5。将后端的 `DEMO_DB_URL`、`DEMO_DB_USERNAME`、`DEMO_DB_PASSWORD` 指向空库中的专用账号，生成独立的 `DEMO_JWT_SECRET`。H5 构建时设置 `VITE_API_BASE_URL=/api`。在本机 Nginx 的 `http` 配置中纳入 `deploy/nginx-agent.conf` 的服务位置规则，把监听端口、静态目录和代理目标改为本机路径。通过 Nginx 地址运行 `scripts/smoke-demo.ps1` 和 `scripts/verify-native-agent.ps1`。后端配置自己的 DeepSeek Key 后，向后者加 `-UseConfiguredModel` 检查真实课程答疑。

## 含拍照答疑数据的升级

先停止旧版后端，再启动同一数据库上的新版后端，等待历史原图登记完成后开放流量，并同步更新 H5 或 App。新版把新原图保存在 MySQL 中。数据库的 `max_allowed_packet` 应大于单张上限 10 MiB，建议保留至少 16 MiB，备份容量应计入原图。

若旧版曾通过公开的 OSS 或 CDN 交付照片，升级期间同时核查历史公开缓存和旧存储桶。保留历史记录的本地原图可在新版会话中按账号读取。此前已删除会话而遗留的旧文件需要通过部署记录确认归属。

## 运行执行记录保留

`AGENT_RUNTIME_HISTORY_RETENTION_DAYS` 默认是 30，从运行结束时开始计算。后台每分钟最多处理 100 个到期的终态运行。升级后此设置也适用于已有终态。设为 `0` 可关闭后续定期清理，已经清理的事件只能从原有备份找回。

清理移除阶段事件和含任务正文的详细检查点，保留任务类型、补充输入重试所需的标识、终态结果及确认回执。活动任务继续使用原检查点恢复。会话删除仍清除关联的运行和数据，备份使用部署者的保留策略。
