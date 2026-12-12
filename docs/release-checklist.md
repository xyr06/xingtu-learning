# 发布检查清单

## 本次 GitHub 源码更新（2026-12-12）

- [x] 合并自适应画像补问：智能体判断充分性、最多三个针对性问题、跳过与恢复、卡片展示及规划背景传递。
- [x] 比较真实远端 main（daff702），保留其引用原文、短句追问及回归测试。恢复已发布的 MIT 许可证与第三方通知。
- [x] 后端完整构建及 368 项测试（359 通过、9 跳过）、引擎切换、13 项前端回归、启动与打包反例检查通过；当前及历史 Git 范围对照私有值扫描通过。
- [x] 公开源码快照独立安装依赖后 H5 构建通过，公开内容只包含源码、模板和说明。
- 推送目标为 main；GitHub CI 的最终结果以本次提交对应 Actions 为准。旧版本标签与附件不作为本次源码验收结果。

本次范围、已知限制与验证见 [更新说明](updates-2026-12-12.md)。

同一份代码支持作者本机使用与部署者独立部署。下列完成项对应当前工作区，不代表已推送 GitHub；历史验收记录保留在后文。

- [x] 本地默认使用 `local`，脚本、IDE 和 Maven 读取 `配置类/.env.agent.local`，默认连接本地 MySQL。
- [x] 作者的模型与 OSS 配置合并到统一私有文件；旧 `.env` 移至 `配置类/private-backup/`，不再自动读取。
- [x] 启动器取消强制关闭 OSS 和额外的数据库/模型属性文件；前端通过同源 API 连接同一后端。
- [x] README 与部署说明区分作者本机使用和 GitHub 独立部署；部署者自行提供数据库、Key 和可选 OSS。
- [x] 公开配置模板无真实凭据，打包排除私有配置、迁移备份、数据库、上传目录和日志。
- [ ] OSS 完整云端上传验证：当前原有凭据被阿里云以 `403 InvalidAccessKeyId` 拒绝；需维护者在私有配置更新有效凭据后复验，不能记为上传成功。
- [x] GitHub CI 的 clean-compose 已完成独立容器安装验证（首次同步 f1a04ca）；本机无 Docker，后续版本以对应提交的 CI 为准。
- [ ] 推送前核对待发布提交与所有附件，重新扫描实际 Git 历史、密钥、私人资源链接及运行数据；工作区原 `.git` 为空时明确记录边界检查未完成。
- [ ] 更新目标版本、提交、标签与发布说明，确认公开仓库与当前验收源码一致后，再执行获授权的 GitHub 发布。

## 历史候选检查记录

以下为对应历史版本的记录；当前启动与部署以根目录 README 为准。

本节为历史候选记录。当时工作区缺少项目级许可证；2026-12-12 已从既有公开仓库恢复 LICENSE（MIT）和 THIRD-PARTY-NOTICES.md。当前公开源码沿用已发布的自绘应用图标，第三方组件许可证原样保留；历史候选检查结果不代表当前版本的检查结果。

| 范围 | 可核对记录 | 发布前需确认 |
| --- | --- | --- |
| 项目 Java、Vue、脚本与文档 | 源码、构建描述及版本化运行记录 | 项目权利主体和项目级许可证 |
| 内置课程图谱、试题与演示资料 | `src/main/resources/demo`、H5 原创试题及 `evals` 数据 | 保留原创标注与分发范围 |
| `uview-plus` | 随组件保留原 `LICENSE` | 保留相应版权声明 |
| 前后端第三方依赖 | Maven `pom.xml`、npm `package-lock.json` | 从依赖元数据核对分发条款及需要保留的通知 |
| H5 图片、标志与 App 图标 | `softwareCup_front/softwareCup_front/static` 和 `manifest.json` | 素材来源与商标使用权限 |
| 容器镜像 | 开发文件指定官方镜像系列 | 发布复验记录标签、镜像摘要与平台 |

H5 锁定文件的 507 项依赖声明了 MIT、Apache-2.0、ISC、BSD-3-Clause、BSD-2-Clause、CC-BY-4.0、BlueOak-1.0.0 或 CC0-1.0。此清单来自依赖元数据。正式分发包需要核对实际纳入的代码和许可证文本。

对重新构建的后端 JAR 核对了 68 个运行依赖，其中 54 个带内嵌许可或声明文件。清单同时记录 507 个 npm 锁定依赖、40 个静态及演示资源的哈希，以及随源码分发的 uview-plus 3.8.15 许可文件。组件引用的远程图标字体仍需核对单独的来源及使用范围。[发行清单](../evals/reports/m7-release-inventory-v1.json)

```powershell
./scripts/inventory-agent-release.ps1 -BackendJar softwareCup_backend/multi-agent-backend/target/multi-agent-backend-0.0.1-SNAPSHOT.jar -Report deliverables/release-inventory.json
```

## 候选包

```powershell
./scripts/package-agent-release.ps1
```

归档按源码目录清单选取文件，并附 `CANDIDATE-MANIFEST.json` 记录每个文件的 SHA-256。配置只纳入 `.env.example`。本机数据库、上传目录、缓存、签名、管理端及个人材料不纳入候选包。评测纳入原创输入与脱敏输出。

## CI 覆盖

`.github/workflows/agent-ci.yml` 按平台拆分，避免把 Windows 专属脚本放到 Linux 运行：

| 作业 | 运行平台 | 覆盖内容 |
| --- | --- | --- |
| `backend-tests` | ubuntu-latest | MySQL 8.4 服务；`mvn verify`（单元/集成测试）；三进程引擎切换 |
| `release-checks` | ubuntu-latest | 评测数据集结构；隐私回归（聊天交接、请求缓存）；源码边界（Git 不可用返回 2）；打包；包完整性检查；包检查回归 |
| `clean-compose` | ubuntu-latest | `smoke-clean-install.ps1`：独立 Compose 项目、随机凭据、临时卷、空库启动与 SSE |
| `startup-windows` | windows-latest | `verify-start-demo-tests.ps1`：8 个启动分支（`mvnw.cmd` 与 Windows 管线只在此运行） |

- `release-checks` 与 `clean-compose` 只调用跨平台脚本；Linux 作业不执行任何 Windows `.cmd`。
- 失败归因：每个步骤有独立名称。构建/测试失败、包检查失败与“环境不具备”（如 Docker 缺失时脚本抛 `Docker Engine and the Compose plugin are required`）在日志中可区分。
- 容器冒烟要求真实 Docker；本机无 Docker，故容器链路在本机仍为未执行状态，不被计为通过。

## 放行记录

- [x] 本机检查从空目录解压候选包并核对文件哈希。
- [x] Windows 原生 MySQL 8.4 与 Nginx 空库复验，覆盖空 Key、本机 401、已配置 Key、SSE 和浏览器恢复。[验收报告](../evals/reports/m7-clean-archive-win84-v1.json)
- [x] 本机隔离空库复验（MySQL 9.4 全新 datadir）：后端 241 项运行（232 通过、9 跳过、0 失败），43 张表 + 原创演示数据初始化，无 Key 冒烟 13 项 PASS，原生规划 4 阶段确认、课程答疑 `MODEL_NOT_CONFIGURED`，真实 DeepSeek 答疑 `VERIFIED`，SSE 首阶段 p95 649 ms（直连）/ 656 ms（本机 Nginx 同源代理）。[验收记录](release-conclusion.md)
- [x] 前端 H5 与 App 资源构建通过（`build:h5`/`build:app` 均 exit=0，源码为当前 `.vue`）。
- [x] 当前工作树重新打包为 `software-cup-agent-candidate-r21.zip`（含 Maven Wrapper），逐文件哈希、排除项与凭据扫描均以包内清单为准。
- [x] 从 r21 解压目录按 README 原始步骤验证**默认数据库路径**（未设 `DEMO_DB_URL`，3307 默认库）：`/health`、`/ready` 200，43 张表 + 演示数据，`smoke-demo.ps1` 13 项 PASS。
- [x] 从 r21 解压目录验证**自定义数据库路径**（设 `DEMO_DB_URL`，跳过默认端口检测）：`/ready` 200，独立库 43 张表，`smoke-demo.ps1` 13 项 PASS。
- [x] `scripts/start-demo.ps1` 的 `$Host` 只读变量冲突已修复；`scripts/verify-start-demo-tests.ps1` 8 个分支全部通过（默认库不可达/可达、自定义库、缺 Java、缺 Wrapper、端口占用、既有后端、Wrapper 失败），并用带缺陷副本验证可拦截。
- [x] `scripts/verify-release-package.ps1` 与 `scripts/verify-release-package-tests.ps1` 通过：正常包通过，删除 Wrapper、篡改内容、缺配置均失败并指出文件，Git 不可用返回“未完成”。
- [x] CI 按平台拆分并通过 YAML 校验：Windows 启动回归移到 `windows-latest`，Linux 作业不执行 Windows `.cmd`。
- [x] 构建上下文 ignore 规则补全父目录白名单（`配置类/deploy/*.Dockerfile.dockerignore`），保证 `pom.xml`、`src/main` 与前端目录不被误排除。
- [ ] 远程 CI 首次触发：仓库尚无远程与执行权限，需推送后触发并记录提交、作业链接与结果。
- [ ] 在 MySQL 8.4 Compose 环境复验空库安装及 SSE 性能（本机无 Docker；需具备 Docker 的机器或 CI）。
- [ ] 核对 [实施计划](../agent开发/learning-agent-implementation-plan.md) 中的评测门槛、独立证据复核与平台支持。
- [ ] 确认项目许可、素材来源、第三方通知及上传内容的公开授权范围。
- [ ] 核对 Git 历史：原 `.git` 目录为空，无法审计历史提交；当前工作树与候选包经扫描不含作者凭据及运行数据。

[发布草稿](release-draft.md) · [发布结论](release-conclusion.md)
