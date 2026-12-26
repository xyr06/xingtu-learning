# 第三方通知

本项目源码（`backend`、`frontend`、`scripts`、`docs`、`evals`、`config/deploy` 等）
由星图项目团队编写，按根目录 `LICENSE`（MIT）分发。

随源码分发的第三方组件与素材通知如下；组件内部的 `LICENSE` 文件一律保留原样，不要删除。

## 1. uview-plus

- 位置：`frontend/uni_modules/uview-plus/`
- 许可证：MIT（Copyright (c) 2024 uiadmin.net）
- 许可证文本随组件保留：`uni_modules/uview-plus/LICENSE`

## 2. Tabler Icons（`runner.svg`）

- 位置：`frontend/static/time-background/runner.svg`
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
- `static/app-icons/*.png`：公开源码使用项目自绘图形。

## 5. 未纳入公开范围的素材

运行数据、上传资料、测试输出及未纳入应用的素材不随源码分发。

## 星图标题字体

frontend/static/fonts/xingtu-song-600.woff2 为 Noto Serif SC 的字重 600 子集，遵循 SIL Open Font License 1.1。详见[字体来源与处理](frontend/static/fonts/README.md)和[许可证](frontend/static/fonts/OFL-NotoSerifCJK.txt)。
