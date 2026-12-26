# 星图本地标题字体说明（XingtuSong）

- **来源字体**：Noto Serif SC（Variable Font，由 Google / Adobe 发布的思源宋体开源字体家族，SIL Open Font License 1.1）。
- **授权文件**：同目录下 `OFL-NotoSerifCJK.txt`。
- **CSS 别名说明**：`XingtuSong` 仅为前端 `@font-face` 中的 CSS 字体族别名，字体文件内部保留原始 `name` 表与开源许可归属，未篡改版权声明。
- **生成与子集方式**：
  1. 从 `NotoSerifSC-VF.ttf` 使用 `fontTools.varLib.instancer` 静态实例化字重 `wght=600`。
  2. 使用 `fontTools.subset` 提取 ASCII、Latin-1、希腊字母（含 `α β ε Σ` 等）、常用标点、箭头、数学负号 `U+2212`、几何与勾叉符号及 GB2312 全部 6763 个简体汉字，去 hinting 后保存为 TrueType（TTF）。
  3. 超过 GB2312 范围的生僻字自动回退到系统宋体（`"Songti SC", "STSong", "SimSun", serif`），保证任何用户课程名或姓名都可读。
- **第三方声明提示**：根目录 `THIRD-PARTY-NOTICES.md` 属共享文件，建议由协调者在发布前补充一条 Noto Serif CJK SC (SIL OFL 1.1) 声明。
