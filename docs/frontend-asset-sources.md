# 前端素材来源清单

日期：2026-12-04　｜　范围：`softwareCup_front/softwareCup_front` 的 `static/`、`pages/`、`components/`、`manifest.json`、`index.html`
用途：交给发布智能体（DS）更新根 README / 发布包的版权与致谢说明。只列事实，「未记录」表示仓库里找不到来源说明，不代表不能用。

核对方式：对源码目录（不含 `node_modules`、`dist`、`unpackage`）检索全部 `/static/...` 引用和外部图片 URL。

- 源码中**没有任何外部图片 URL**（原先首页默认封面引用的第三方 OSS 地址已替换）。
- 源码中**没有对已删除素材的引用**。

---

## 1. 本轮新增：项目原创 SVG（无第三方版权）

| 文件 | 用途 | 引用位置 |
|---|---|---|
| `static/brand/tabs/home.svg` `starchat.svg` `library.svg` `profile.svg` | 底部标签栏图标的源文件 | 不直接引用，栅格化为下方 PNG |
| `static/home.png` `home-active.png` `starchat.png` `starchat-active.png` `library.png` `book-active.png` `profile.png` `profile-active.png` | 标签栏图标（uni-app 原生 tabBar 需要 PNG） | `pages.json` → `tabBar.list` |
| `static/set-types/postgraduate.svg` `final.svg` `special.svg` `comprehensive.svg` `video.svg` | 题集分类图标 | `pages/library/library.vue`、`favorites.vue`、`question-set-detail.vue` |
| `static/brand/tweet-cover-default.svg` | 首页学习推文默认封面 | `pages/home/home.vue` → `DEFAULT_TWEET_COVER` |
| `static/brand/xingtu-mark.svg` | 浏览器标签页图标（favicon） | `index.html` |

重新生成标签栏 PNG：`node tmp/fe-accept/pw/render-tab-icons.mjs`（用本机 Chrome 把 SVG 栅格化，输出 240×240 透明底）。
总览图：`demo_assets/frontend/23-asset-contact-sheet.png`。

## 2. 沿用的项目自有素材

| 文件 | 用途 | 来源 | 结论 |
|---|---|---|---|
| `static/app-icons/*.png`（17 个尺寸） | App 启动图标（`manifest.json` → `icons`）、关于页 Logo（`pages/profile/about.vue`） | 2026-07-20 由团队用 AI 工具生成，画面为蓝色星图球体，无可见水印 | **保留**。是否用于正式包由 DS 决定 |
| `static/demo-question-set.json` | 「填入示例」的三道演示题 | 文件内自述「项目内编写的三道基础示例题」 | **保留**，属演示数据，讲解时要说明 |

## 3. 第三方素材（需保留版权声明）

| 素材 | 位置 | 用途 | 许可 | 处理 |
|---|---|---|---|---|
| Tabler Icons — `icon-tabler-run` | `static/time-background/runner.svg` | 首页 / `TimeBackground.vue` 的时段背景小人（24×24 线条图标，文件内保留 `icon-tabler` 类名） | MIT | **保留**，发布包需附 Tabler Icons 的 MIT 许可声明 |
| uview-plus | `uni_modules/uview-plus/`（含 `LICENSE`） | 全局 UI 组件与图标字体，`<up-icon>` 在页面中使用 303 处 | MIT（Copyright (c) 2024 uiadmin.net） | **保留**，不修改组件库；`LICENSE` 文件已随模块存在 |
| uni-app 运行时 | `node_modules/@dcloudio/*` | 框架 | 以 DCloud 官方声明为准 | 不改动 |
| Vue 3.4.21、vue-i18n 9.14.5 | `node_modules` | 框架 | MIT | 不改动；`vue-i18n@9` 安装时有「停止维护」提示，属非阻塞告警 |

项目 `static/` 下**没有自带字体文件**。

## 4. 本轮移除的素材

原文件备份在 `tmp/fe-accept/assets-backup/`（仅本地，不进发布包）。

| 文件 | 移除原因 | 替代 |
|---|---|---|
| `static/starchat.png`（旧标签图标） | 画面是 React 商标图 | 原创 `brand/tabs/starchat.svg` → 重新栅格化 |
| `static/starchat-active.png`（旧） | 画面是电离辐射警示标志 | 同上 |
| `static/reactjs-line.png`、`static/contract.png` | 第三方商标 / 未被引用 | 无需替代 |
| `static/kaoyanzhenti.png` `mingxiaoqimo.png` `zhuanxianglianxi.png` `zonghelianxi.png` `video.png` | 来源未记录的图标包风格图片 | 原创 `set-types/*.svg` |
| `static/logo.png` | 未被引用（`manifest.json` 示例里的路径是模板注释，不是实际配置） | 无需替代 |
| `static/app-logo.png`（3.3 MB） | AI 生成图，带生成工具水印，且体积大 | 关于页改用 `app-icons/192x192.png` |
| 首页默认封面 `https://oss-beijing-m8.openstorage.cn/.../start-node-icon.png` | 第三方 OSS 地址，来源与许可不明 | 原创 `brand/tweet-cover-default.svg` |

## 5. 不在前端仓库内、需 DS 自行确认的素材

| 素材 | 来源 | 说明 |
|---|---|---|
| 首页「学习推文」的标题与封面 | 后端 `/articles/recommendations`、`/demo/media/network-cover.svg` | 内容与封面由后端提供，属后端/演示数据范围，前端未核实其版权 |
| 课程「计算机网络 · v1」的资料内容 | 后端课程库 | 同上 |

## 6. 给 DS 的发布说明建议

1. 第三方致谢里列出：uview-plus（MIT）、Tabler Icons（MIT）、uni-app（DCloud）、Vue（MIT）。
2. 不要删除 `uni_modules/uview-plus/LICENSE`。
3. 截图见 `demo_assets/frontend/`（22 张 786×1702，393×851 @2x；另 1 张素材总览图 820×560）；讲解口径见 `docs/frontend-acceptance.md` §6–§7；发布事项见 `docs/frontend-release-handoff.md`。
