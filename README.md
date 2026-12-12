# 星图——个性化学习系统

星图是一个持续优化的个人学习应用，提供星图对话、学习画像、学习路径、每日计划和资料管理。模型只在后端配置，前端不接受用户填写模型 Key。

画像采集先确认课程、目标、基础、学习周期和每日投入时间，再由星图智能体判断信息是否足够。信息笼统时最多补问三个会影响规划的问题，例如考试范围、具体薄弱点或现有资料；已经提供的信息不重复问，信息充分时直接生成画像。每题都可跳过，回答和进度持久保存，补充信息进入画像并传给后续规划。

最近的源码变更、与 v0.1.1 的比较及已知限制见 [2026-12-12 更新说明](docs/updates-2026-12-12.md)。

## 两种使用情况，同一份代码

| 使用情况 | 配置与数据 |
| --- | --- |
| 作者本机运行 | 使用自己的本地 MySQL、模型 API Key 和阿里云 OSS，启动前后端 |
| GitHub 独立部署 | 只分发源码和空白模板；部署者配置自己的数据库、Key 和可选 OSS |

GitHub 分发版没有单独的业务分支或特殊运行模式。脚本、IDE、Maven 默认使用 `local`，共同读取 **`配置类/.env.agent.local`**。后端会从工作目录或程序位置寻找项目根目录；不再自动读取模块中的旧 `.env`，也不会默认连接作者的 RDS。

## 本地启动

需要 Java 17/21、Maven 3.9+（或 Maven Wrapper）、Node.js 22.12+ 和已启动的 MySQL 8.0+。

首次自行部署时，从项目根目录复制模板：

```powershell
Copy-Item ./配置类/.env.example ./配置类/.env.agent.local
```

填写自己的 `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USER`、`DB_PASSWORD`。本地默认连接 `127.0.0.1`；端口、数据库名和账号以私有文件为准，不使用作者机器的专用值。

从项目根目录执行：

```powershell
powershell -NoProfile -File .\start-local.ps1
```

脚本检查本地数据库、构建后端和 H5、启动服务。首次启动会生成并保存 JWT 签名密钥及历史凭据主密钥；后续沿用已有值。若已有加密数据但缺少主密钥，会要求恢复原值。脚本不会另行生成一套数据库、模型或 OSS 运行配置。

默认 H5 为 `http://127.0.0.1:19292`，后端为 `http://127.0.0.1:19280`。修改私有文件中的 `H5_PORT`、`BACKEND_PORT` 后重启即可。

```powershell
powershell -NoProfile -File .\start-local.ps1 -Stop
```

停止命令只处理启动记录中身份一致的进程，不按端口停止其他程序。

## IDE 与 Maven

先运行一次上面的配置引导，或自行填写有效的 `JWT_SECRET` 和 `AGENT_CREDENTIAL_MASTER_KEY`。IDE 直接运行 `MultiAgentBackendApplication`，不需要额外 profile、云数据库地址或环境变量文件。

Maven 在后端模块目录执行：

```powershell
cd softwareCup_backend/multi-agent-backend
.\mvnw.cmd spring-boot:run
```

已安装 Maven 时，也可以使用 `mvn spring-boot:run`。两者读取同一份私有配置，使用同一个数据库、模型与 OSS；与一键脚本启动的后端不要同时占用相同端口。

前端热更新模式在另一个终端执行：

```powershell
cd softwareCup_front/softwareCup_front
npm ci
npm run dev:h5
```

Vite 只从私有文件中读取前后端端口，通过 `/api` 代理到后端，不向浏览器注入 Key 或 OSS 凭据。无需使用热更新时，直接运行根目录启动脚本即可。

## 两个独立智能体

- 星图聊天智能体：`DEEPSEEK_API_KEY`、`DEEPSEEK_BASE_URL`、`AGENT_DEEPSEEK_MODEL`；视觉能力由 `STAR_AGENT_VISION` 控制。
- 资料解析智能体：`MATERIAL_AGENT_API_KEY`、`MATERIAL_AGENT_BASE_URL`、`MATERIAL_AGENT_MODEL`、`MATERIAL_AGENT_VISION`，可使用独立的供应商和 Key。

两组 Key 均只保存在服务端私有配置中。`auto` 按已确认的型号能力判断；模型不支持视觉时，页面明确提示，文本资料仍优先本地抽取。缺少模型 Key 时可以启动服务，相关 AI 功能会明确提示未配置。

## OSS 与文件保存

本机需要自己的 OSS 时，在私有配置中填写 `OSS_ENABLED=true` 及 `OSS_BUCKET_NAME`、`OSS_ENDPOINT`、`OSS_PUBLIC_DOMAIN`、`OSS_ACCESS_KEY_ID`、`OSS_ACCESS_KEY_SECRET`。启动脚本不再强制关闭 OSS，IDE 和 Maven 使用相同设置。

公开模板默认 `OSS_ENABLED=false`，部署者可以先使用本地文件存储，再配置自己的 OSS。项目不提供作者的桶、域名或访问密钥。支持 OSS 的图片、头像和资源链路使用该配置；私有原文资料仍需本地持久化和账号鉴权，不能把启用 OSS 理解为所有文件都会自动迁移。

`UPLOAD_DIR` 相对项目根目录解析，因此从 IDE、Maven 或脚本启动不会写入不同目录。备份时同时备份数据库、上传目录和私有配置。修改 OSS 设置不会迁移既有文件或改写历史资源链接。

## GitHub 分发与部署

公开内容仅包含源码、`配置类/.env.example`、部署和构建说明。以下内容禁止进入 Git 或发布附件：

- `配置类/.env.agent.local`、其他真实 `.env*` 和 `配置类/private-backup/`；
- 数据库目录、上传资料、日志、进程记录和本机运行属性文件；
- 模型 Key、OSS AccessKey、私有桶和资源链接、数据库口令及签名文件。

部署者下载源码后，按上面的步骤复制模板、填写自己的服务配置并启动。迁移备份只在作者本机保留，程序不读取它。Docker 部署同样使用部署者自己的配置，见 [部署说明](docs/deployment.md)。

```powershell
powershell -NoProfile -File ./scripts/package-agent-release.ps1 -Output deliverables/xingtu-source.zip
powershell -NoProfile -File ./scripts/verify-release-package.ps1 -Package deliverables/xingtu-source.zip
```

根目录没有有效 Git 历史时，源码边界检查会明确报告未完成；不能把包内容校验通过当作 Git 历史扫描通过。更新前按 [发布清单](docs/release-checklist.md) 核对目标提交与附件。生成候选包不会自动推送 GitHub。

## 目录

- `softwareCup_backend/multi-agent-backend`：Java 后端和自动化测试。
- `softwareCup_front/softwareCup_front`：uni-app Vue 3 前端。
- `配置类`：统一私有配置、公开模板和 Docker/Nginx 配置。
- `docs`、`agent开发`：设计、部署和维护文档；历史记录需按对应版本理解。
- `scripts`、`evals`：构建、打包、验证和评测。
- `web`：独立管理端，默认关闭。

自动化测试内部保留隔离数据库和测试 profile，不构成另外一套用户部署方式。配置加载器的回归可在后端模块运行 `mvn test -Dtest=LocalEnvironmentPostProcessorTest`。Docker 和 Android 的实测范围需在相应发布记录中单独列明。
