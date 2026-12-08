# 第三方通知（D12 候选与公开源码）

本项目源码（`softwareCup_backend`、`softwareCup_front`、`scripts`、`docs`、`evals`、`deploy` 等）
由星图项目团队编写，按根目录 `LICENSE`（MIT）分发。

随源码分发的第三方组件与素材通知如下；组件内部的 `LICENSE` 文件一律保留原样，不要删除。

## 1. uview-plus

- 位置：`softwareCup_front/softwareCup_front/uni_modules/uview-plus/`
- 许可证：MIT（Copyright (c) 2024 uiadmin.net）
- 许可证文本随组件保留：`uni_modules/uview-plus/LICENSE`

## 2. Tabler Icons（`runner.svg`）

- 位置：`softwareCup_front/softwareCup_front/static/time-background/runner.svg`
- 许可证：MIT（Copyright (c) 2020-2024 Paweł Kuna）
- 许可证文本：

```
MIT License

Copyright (c) 2020-2024 Paweł Kuna

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## 3. 前端框架与构建依赖

- uni-app / `@dcloudio/*`：以 DCloud 官方声明为准（`node_modules`，不随源码快照分发）。
- Vue 3、vue-i18n、Vite 等：各自 MIT/Apache-2.0 许可证；`package-lock.json` 记录锁定版本，
  依赖许可证文本在安装后位于 `node_modules/<pkg>/LICENSE`。

## 4. 本项目原创素材（登记见 `docs/frontend-asset-sources.md`）

- `static/brand/tabs/*.svg`、`static/set-types/*.svg`、`static/brand/tweet-cover-default.svg`、
  `static/brand/xingtu-mark.svg`：项目原创 SVG，无第三方版权。
- 标签栏 PNG（`static/home*.png`、`static/library.png`、`static/starchat*.png`、`static/profile*.png`）：
  由上述原创 SVG 栅格化而来。
- `static/app-icons/*.png`：团队用 AI 工具生成（2026-07-20）。其公开分发权利未确认，
  公开源码快照里替换为自绘几何图标（见 `公开源码快照` 的 `static/app-icons/`，由发布脚本生成，
  与项目团队声明同为可分发素材）。

## 5. 未纳入公开范围的素材

历史比赛管理端（`web/`）、`demo_assets/`、个人材料、未确认分享依据的第三方图标包与商标图，
均不进入候选包与公开源码快照。
