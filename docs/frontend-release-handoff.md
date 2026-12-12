# 前端 → 发布智能体交接

日期：2026-12-04　｜　范围：`softwareCup_front/softwareCup_front`（H5 与 App 前端资源）

详细证据在 `docs/frontend-acceptance.md`，素材与版权在 `docs/frontend-asset-sources.md`。本文只列发布需要知道的事。

## 1. 可冻结版本

- 源码状态：2026-12-04 21:53 的工作目录。没有 git 仓库，无法给出提交号。
- `pages/starchat/starchat.vue` 最后修改 21:34:28，这次修改不是前端智能体做的。前端的核心流程验收（21:43–21:46）和已发布的截图都是在这之后跑的。
- **`tmp/fe-accept/build-check/app/dist/` 下的构建产物早于 21:34，不能直接用于发布**，需要重跑。

| 构建 | 状态 | 说明 |
|---|---|---|
| `npm run build:h5` | 通过（20:28，旧于 21:34 的源码） | 直连后端的部署用 |
| `VITE_API_BASE_URL=/api npm run build:h5` | 通过（20:31，同上） | 同源部署用，见 §3 |
| `npm run build:app` | 通过（20:32，同上） | 仅 App 前端资源，**没有 APK** |

本轮的 `node_modules` 是从项目已安装目录镜像来的，不是一次干净的 `npm ci`。上一轮（16:29）`npm ci` 通过，`package-lock.json` 之后没有改动。正式打包请用干净 `npm ci`。

## 2. 修改范围

新增：`config/backendAddress.js`、`utils/storageScope.js`、`utils/chatRecovery.js`、`utils/loading.js`、`evals/runners/verify-backend-address.mjs`、`evals/runners/verify-chat-recovery.mjs`、`static/brand/` 与 `static/set-types/` 下 11 个 SVG。

修改：`config/runtime.js`、`utils/requestCache.js`、`pages/profile/settings.vue`、`pages/login/login.vue`、`pages/starchat/starchat.vue`、`pages/home/home.vue`、`pages/profile/about.vue`、`pages/library/practice-list.vue`、`pages/library/library.vue`、`pages/library/favorites.vue`、`pages/library/question-set-detail.vue`、`index.html`、`static/` 下 8 个标签栏 PNG。

移除（备份在 `tmp/fe-accept/assets-backup/`）：`static/app-logo.png`、`contract.png`、`reactjs-line.png`、`logo.png`、`kaoyanzhenti.png`、`mingxiaoqimo.png`、`zhuanxianglianxi.png`、`zonghelianxi.png`、`video.png`。

没有动：`pages.json`、`manifest.json`、`api/agent.js`、`pages/starchat/agent-run.vue`、根 README、部署文档、CI、后端。

## 3. 部署配置变化（重要）

前端后端地址规则变了，部署文档需要同步：

| 部署方式 | 做法 |
|---|---|
| 同源（推荐） | 构建时 `VITE_API_BASE_URL=/api`；网站服务器把 `/api/` 转发到后端 8080 并去掉前缀（与 `配置类/deploy/nginx-agent.conf` 一致）。用户在设置页看到的默认地址就是 `/api` |
| 不同源 | 构建时不设该变量，默认地址为 `http://127.0.0.1:8080`；用户可在登录页「后端服务地址」改成实际地址 |

- 网页版允许以 `/` 开头的同源路径，或完整的 http(s) 地址；其他写法会被拒绝。
- App 只接受完整 http(s) 地址，不接受相对路径。
- 同源链路已用模拟服务验证通过；**真实 nginx 未验证**。
- 设置页换地址会清除登录态和账号相关缓存，需要重新登录。

## 4. Android 状态

**未执行。** 没有当前版本的 APK，没有真机，本机没有 HBuilderX 和 `adb`。仓库里 `unpackage/release/apk/` 的两个包是 2026-07-20 的旧版本。

打包前需要处理：

1. `manifest.json` 没有 `usesCleartextTraffic` 配置，Android 9+ 访问 `http://` 后端可能被拦截。请在 HBuilderX 界面核对当前版本的对应选项后再改。
2. 权限 18 项，其中 `READ_PHONE_STATE`、`GET_ACCOUNTS`、`READ_LOGS`、`WRITE_SETTINGS`、`MOUNT_UNMOUNT_FILESYSTEMS`、`FLASHLIGHT` 对本应用非必要。
3. `INTERNET` 未显式列出。

真机验收清单见 `docs/frontend-acceptance.md` §5.3，共 8 项，全部未执行。

## 5. 截图与素材

- `demo_assets/frontend/`：23 张。`01`–`22` 为 786×1702（393×851 @2x，真实后端，当前源码）；`23` 是素材总览图。上一版备份在 `tmp/fe-accept/shots/superseded-v1/`。
- 3 分钟演示步骤：`docs/frontend-acceptance.md` §7。
- 版权说明需要列出：uview-plus（MIT）、Tabler Icons（MIT）、uni-app（DCloud）、Vue（MIT）。不要删除 `uni_modules/uview-plus/LICENSE`。
- `static/app-icons/` 的 App 图标是 AI 生成、无可见水印；是否用于正式包由你决定。

## 6. 剩余阻塞

| # | 事项 | 归属 | 是否阻塞 H5 演示 |
|---|---|---|---|
| 1 | 构建产物早于 21:34 的源码，需重跑 | DS | 否（重跑即可） |
| 2 | 真实 nginx 下的同源 `/api` 未验证 | DS | 否（演示可用直连） |
| 3 | `agent-run.vue` 无路由无入口；`docs/demo-script.md` 的「星图 → 学习 Agent → 自动选择」在当前前端找不到 | 内核 + DS 对齐后改文档 | 否，但演示脚本要改 |
| 4 | 课程问答**处理中刷新**会中断任务并显示失败文案 | 内核 | 否（演示时别在生成中刷新） |
| 5 | 课程问答间歇性核验失败（4 次中 1 次） | 内核 | **有风险**：演示前先试问一遍 |
| 6 | 「更新每日计划」按提示只填 `每天60分钟` 会落回通用引导，需用完整句 | 内核 | 否（可不演示） |
| 7 | 每账号活动任务上限 3，对话页没有取消入口 | 内核 + 前端 | 演示账号请用新注册的 |
| 8 | Android 全部未验证 | DS | 不阻塞 H5；阻塞 Android 发布 |

H5 演示：**不阻塞**，前提是上表第 1、5 项处理。
Android：**阻塞**。
