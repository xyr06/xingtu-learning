# 发布结论（本机验收，2026-12-04 第五阶段）

本文档记录五个阶段的部署复现、集成验收、CI 平台匹配与候选包检查的真实执行结果，区分“已实测通过”“未执行/待确认”“阻塞”，不把未运行项写成通过。

> 运行验收记录 `agent开发/runtime-verification.md` 是跨轮次的历史日志，其中数字对应各自轮次的代码与环境；当前默认 `AGENT_ENGINE=native`，最近一次全量后端回归为 **241 项运行：232 项通过、9 项跳过、0 项失败**。

## 已经具备什么

1. **推荐启动路径可用（本轮修复并实测）**
   - 修复 `scripts/start-demo.ps1` 的 `$Host` 只读变量冲突（改为 `TargetHost`/`TargetPort`）；同时检查其余脚本，未发现其他误用 PowerShell 自动变量。
   - 新增 `scripts/verify-start-demo-tests.ps1`：用命令替身隔离覆盖 8 个分支。默认库不可达（拒绝并提示下一步）、默认库可达（继续）、自定义 `DEMO_DB_URL`（跳过默认检测）、缺 Java、缺 Wrapper、端口被占、既有健康后端、Wrapper 失败传递退出码。用带缺陷副本验证：回归能拦截 `$Host` 缺陷。
   - 从 r20 干净解压目录（无 `.env.demo`、无作者配置）按 README 原始步骤实测两条路径（r21 复用了相同启动脚本，未再重复计费调用）：
     - **默认路径**（未设 `DEMO_DB_URL`，3307 默认库）：约 52 秒就绪，`/health`、`/ready` 200，43 张表 + 演示数据，`smoke-demo.ps1` 13 项 PASS。
     - **自定义路径**（设 `DEMO_DB_URL` 指向独立库，跳过默认端口检测）：约 24 秒就绪，`/ready` 200，独立库 43 张表，`smoke-demo.ps1` 13 项 PASS。
   - 说明：TCP 端口检测只说明端口可连接；数据库认证与表结构由后端启动时实际校验，不因端口可达宣称业务就绪。

2. **可复现运行（隔离空库）**
   - 43 张表由空库自动创建；`DEMO_NETWORK_BASICS` 三道示例题、1 张知识图谱（12 个知识点）、1 篇文章、1 个视频样本均就绪。
   - 后端全量回归 **241 项运行：232 通过、9 跳过、0 失败**（隔离库、demo profile）。本机沙箱禁止 Mockito 内联 mock maker 的 JVM 自附加，全量单元测试需加 `-DargLine=-javaagent:…byte-buddy-agent.jar`；普通机器与 CI 直接 `mvn test` 即可。
   - 无 Key 时课程答疑返回 `MODEL_NOT_CONFIGURED`；前序阶段已用授权 Key 复验真实答疑 `VERIFIED`，本轮未重复付费调用。

3. **发布包自动检查**
   - `scripts/verify-release-package.ps1`：清单、逐文件哈希、包内文件与清单互对应、必要启动/部署/前端/文档文件、敏感内容排除、凭据特征；Git 不可用或扫描为空返回 2 并标记“未完成”。
   - `scripts/verify-release-package-tests.ps1`：正常包通过；漏 `mvnw.cmd`、篡改内容、缺配置失败并指出文件；Git 不可用返回 2。
   - `scripts/verify-start-demo-tests.ps1`：启动分支回归（见上）。
   - CI `clean-compose` 作业已串入打包、包检查、包回归与启动回归。

4. **候选包（本轮生成并核对）**
   - `deliverables/software-cup-agent-candidate-r21.zip`：源文件数量与逐文件 SHA-256 以包内 `CANDIDATE-MANIFEST.json` 为准（不在此手写），包内清单与打包时刻源码一致。
   - 排除项实测为 0：真实 `.env*`（仅 `.env.example`）、私钥、`node_modules`、`target`、`dist`、上传目录、`web` 历史管理端、`demo_assets`、个人材料。
   - 发布边界内凭据特征扫描 0 命中。旧包 r18、r19 等保留。

## 交接状态与候选包快照

- `r21` 是本阶段打包时刻的工作树稳定快照：内核 Agent 与前端 Agent 在 16:31 后无改动，已稳定约 35 分钟；r21 额外包含本阶段的 CI 平台拆分、构建上下文 ignore 修复与文档更新。
- 包内清单与打包时刻源码逐文件一致（0 变更/0 增/0 删）。若之后仍有 Agent 改动，这些改动不在 r21 内；届时重新打包并同步更新 `release-draft.md`、`release-checklist.md` 与本文的版本号。
- r19、r20 及更早候选包保留，不重复实现已通过项。

## CI 平台划分（本阶段）

- `.github/workflows/agent-ci.yml` 已按平台拆分，并通过 YAML 语法校验（四个作业）：
  - `backend-tests`（ubuntu-latest）：MySQL 8.4 服务、`mvn verify`、三进程引擎切换。
  - `release-checks`（ubuntu-latest）：数据集结构、隐私回归、源码边界、打包、包完整性检查、包回归；均只调用跨平台脚本。
  - `clean-compose`（ubuntu-latest）：`smoke-clean-install.ps1`，需真实 Docker。
  - `startup-windows`（windows-latest）：`verify-start-demo-tests.ps1`（`mvnw.cmd` 与 Windows 管线只在此运行）。
- 之前 `verify-start-demo-tests.ps1` 被放进 ubuntu 作业，属于平台错配；现已移到 Windows 作业，Linux 作业不再执行任何 Windows `.cmd`。
- 失败归因：每个步骤有独立名称；构建/测试失败、包检查失败与“环境不具备”（如 Docker 缺失）在日志中可区分。

## 容器链路准备（本阶段）

- 已核对 `配置类/compose.agent.yaml`：db 健康后才起后端（依赖 `service_healthy`），后端 `/ready` 健康后才起 H5；同源 `/api` 由 Nginx 反代（`proxy_buffering off` 保障 SSE）；持久卷 `agent-db`、`agent-uploads`；`smoke-clean-install.ps1` 使用随机 `agent-smoke-*` 项目、随机凭据与临时卷，`down --volumes` 只清理本次资源。
- 已修正 `配置类/deploy/backend.Dockerfile.dockerignore` 与 `配置类/deploy/h5.Dockerfile.dockerignore`：补全父目录白名单，确保 `pom.xml`、`src/main`、前端目录与 `配置类/deploy/nginx-agent.conf` 不被 `**` 误排除。
- **未执行**：本机无 Docker Engine。上述仅为配置修复，不等于容器验收通过。

## 未执行 / 环境限制（不写成通过）

- **H5/App 从解压目录重构建未完成**：本机沙箱禁止 npm 缓存写入与 esbuild 子进程，`npm ci`/`npm run build:h5` 在解压目录失败（属沙箱限制，非包缺陷）；前端构建状态沿用前端侧 `build.log`（`build:h5`/`build:app` 均 exit=0）。
- **容器链路未执行**：本机无 Docker Engine、无 WSL 发行版。
- **远程 CI 未触发**：仓库尚无远程与执行权限。
- Android 真机与 APK 未执行；公开授权与独立人工复核未完成。

## 还有哪些明确阻塞

1. **Docker 容器链路未执行**：需在具备 Docker 的环境执行 `scripts/smoke-clean-install.ps1`（或推送后由 `clean-compose` 作业承接），记录容器空库安装与 SSE 耗时。

   首次触发远程 CI 的步骤（需用户授权）：
   1. 在具备权限的远程仓库推送 `main` 分支。
   2. 打开 Actions →「Learning Agent checks」→ Run workflow（或直接 push），分别观察 `backend-tests`、`release-checks`、`clean-compose`、`startup-windows`。
   3. 记录触发提交 SHA、各作业链接与结论；失败时保存脱敏日志。
   4. 本地无 Docker 时，可在具备 Docker 的机器执行 `smoke-clean-install.ps1` 并保存日志。

2. **Android 未真机验收、无 APK**：当前只交付 H5/App 资源。
2. **Android 未真机验收、无 APK**：当前只交付 H5/App 资源。
3. **公开授权未齐**：无项目级开源许可证；`static/` 品牌图/分类横幅/App 图标与 uview-plus 引用的远程 iconfont 需权利人确认或替换为原创；评测的“独立人工复核”未完成。
4. **Git 历史无法审计**：原 `.git` 目录为空，只能检查当前源码与候选包；`verify-release-package.ps1` 的源边界扫描在本机返回“未完成”（2）。
5. **远程 CI 尚无通过证据**：本机无法推送或触发 GitHub Actions。

## 需要权利人确认的选项（集中列出，未擅自认定）

- 项目级开源许可证：MIT / Apache-2.0 / GPL-3.0 / 或暂不公开源码，由权利人选择；选择后补 `LICENSE` 与 `NOTICE`。
- 静态素材：品牌图、分类横幅、App 图标、远程 iconfont 的来源与商标使用范围。
- 历史课程上传文件与个人材料的分享依据。
- 对外发布动作（推送到远程仓库、创建 GitHub Release、上传候选包与视频）的授权范围。

## 下一步具体操作（按负责人）

- [ ] 部署/发布：在具备 Docker 的机器或 CI 执行 `scripts/smoke-clean-install.ps1`，记录容器空库安装与 SSE 耗时证据。
- [ ] 前端：确认从干净目录构建 H5/App 的记录；替换或确认静态素材来源；确认 Android 真机状态（当前无 APK）。
- [ ] 权利人：确定项目许可证、第三方声明与公开授权范围。
- [ ] 内核/评测：完成独立人工复核口径。
- [ ] 用户：授权后推送、创建 Release 并上传候选包与视频；未授权前保持本地，不修改线上服务。

## 四轮累计已修正的脚本

- `scripts/start-demo.ps1`：`$Host` 改为 `TargetHost`；增加 Java、Wrapper、默认演示库检查；数据库探测明确为 TCP 端口检查；错误信息可指导下一步，不停止他人进程。
- `scripts/package-agent-release.ps1`：补入 Maven Wrapper 白名单；兼容 Windows PowerShell 5.1（无 BOM 安全，`agent开发` 用字符码构造）。
- `scripts/verify-release-package.ps1`、`scripts/verify-release-package-tests.ps1`：新增发布包检查与回归。
- `scripts/verify-start-demo-tests.ps1`：新增启动分支回归（8 个分支）。
- `scripts/check-release-sources.mjs`：Git 不可用/空扫描范围返回 2（未完成）。
- `scripts/smoke-demo.ps1`：管理接口 404 检查兼容 Windows PowerShell 5.1 与 7。
