# MGMemo - 极简 Markdown 备忘录

[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-blue)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material3-green)](https://developer.android.com/jetpack/compose)
[![License](https://img.shields.io/badge/license-MIT-orange)](LICENSE)

> 一款专注写作体验的 Android Markdown 备忘录应用，支持实时预览、WYSIWYG 编辑、语音输入、AI 摘要、图片内嵌、PDF/Word 导出等。

## ✨ 功能特性

| 功能 | 状态 | 说明 |
|------|------|------|
| Markdown 编辑 | ✅ | 含实时预览、双栏/单栏/WYSIWYG 多种模式 |
| 所见即所得 | ✅ | 渲染后直接编辑，Turndown.js 自动回写 MD |
| AI 智能摘要 | ✅ | 生成一次即与笔记关联保存，再次点击直接展示 |
| AI 起标题 | ✅ | 一键根据正文拟标题，也可手动编辑（标题不会被自动覆盖） |
| AI 一键分类 | ✅ | 读取全部笔记，按主题自动归类并写回标签 |
| AI 推荐标签 | ✅ | 结合全部笔记类型推荐候选标签，点选即用 |
| 代码高亮 | ✅ | highlight.js 支持 190+ 语言 |
| LaTeX 公式 | ✅ | 预览 KaTeX；**导出时离屏渲染成 PNG 嵌入 PDF / Word** |
| Mermaid 图表 | ✅ | 预览 Mermaid；**导出同样走离屏截图**（超时则自动回退源码） |
| 超链接 | ✅ | 可点击跳系统浏览器；PDF 蓝色下划线，Word 蓝色下划线 + 附地址；只允许 http/https/mailto |
| 图片内嵌 | ✅ | Base64 图片缩略图+大图预览，可删除 |
| 语音输入 | ✅ | SpeechRecognizer + Intent 降级链（华为适配） |
| 导出 PDF | ✅ | 原生 Canvas 渲染（分级字号/加粗/表格/图片/分页），默认存到「下载/MGMemo」 |
| 导出 Word | ✅ | 真正的 WordprocessingML（Word / WPS / Google Docs 均可正常打开） |
| 导出 Markdown | ✅ | 纯 .md 文件分享，默认存到「下载/MGMemo」 |
| 原生 HTML | ✅ | 笔记里的 HTML 会被结构化解析并渲染（不是显示源码） |
| 分享纯文本 | ✅ | 剥离全部 Markdown/HTML 标记，输出可读文本 |
| 打开方式 | ✅ | 支持 .md/.markdown/.txt 文件导入 |
| 标签管理 | ✅ | 统一入口：新建 / 重命名 / 删除 / 绑定笔记 |
| 置顶 / 星标 | ✅ | 长按笔记即可，置顶永久排最前且不改动更新时间；星标可一键筛选 |
| 单篇分享 | ✅ | 长按 → 分享正文（纯文本）或分享为 .md 文件 |
| 应用内更新 | ✅ | 从 GitHub Release 检查更新，支持镜像下载 + 直接唤起系统安装器 |
| 备份与恢复 | ✅ | 导出 / 导入 JSON 备份（笔记 + 历史版本 + 置顶星标，**不含 API Key**），支持合并或覆盖导入 |
| 撤销/重做 | ✅ | 30 步历史栈 |
| 自动保存 | ✅ | 500ms 防抖 |
| 生物识别锁 | ✅ | 指纹/面部解锁 |
| 深色模式 | ✅ | 亮色/暗色/护眼绿 |
| 应用图标 | ✅ | 绿色主题自适应图标 + 单色主题图标 + 全密度 PNG |

### AI 能力的边界（安全设计）

- **AI 起标题**：生成结果先填入弹窗，确认后才落库；手动标题不会被正文自动覆盖
- **AI 分类**：只「追加」标签，**绝不删除**你已有的标签；改动前弹窗逐条确认（可勾选）
- **AI 摘要**：生成一次即随笔记保存，后续点击直接展示，可手动「重新生成」
- **AI 推荐标签**：结合全部笔记标题给出候选，点选即用，不自动写入

### 已知限制（如实标注）

| 能力 | 预览 | 导出 PDF / Word |
|---|:--:|:--:|
| 数学公式 | ✅ KaTeX | ✅ 离屏截图嵌入 |
| Mermaid 图表 | ✅ Mermaid | ✅ 离屏截图嵌入 |
| 嵌套列表 | ✅ 最多 3 层缩进 | ✅ 同步保留 |
| 任务列表 | ✅ 预览里可点击勾选，直接改写 Markdown | ✅ ☑/☐ 符号 |

> 这些差异来自「预览走浏览器、导出走 Kotlin」的双管线结构，不是漏修；
> 每版逐条消灭，不做含糊宣传。

## 🛠️ 技术栈

- **语言**: 100% Kotlin
- **UI**: Jetpack Compose + Material3
- **架构**: MVVM (AndroidViewModel + StateFlow)
- **数据库**: Room (SQLite)
- **预览渲染**: Kotlin 端渲染（HtmlRenderer）+ WebView 仅负责显示；高亮/公式/图表为异步渐进增强
- **AI**: Retrofit + OkHttp（OpenAI 兼容接口）
- **构建**: Gradle 9.0 + AGP 9.0 + Kotlin 2.0

## 🖼️ 预览渲染（不依赖 CDN）

Markdown → HTML 全部在 Kotlin 端完成，WebView 页面里**没有任何阻塞式外部脚本**：

- **首屏正文直接内联进 HTML** → 打开笔记立刻可见，不会再因 CDN 超时而一直白屏
- 内容更新走 `setHtml()`，只替换正文片段，不重载页面（保留滚动位置、无闪烁）
- 代码高亮 / KaTeX 公式 / Mermaid 图表在首屏之后**异步加载**：加载成功则美化，失败也不影响正文（图表会退化为可读源码）
- 所见即所得的 HTML → Markdown 由 `MarkdownWriter` 纯 Kotlin 实现（不再依赖 Turndown）
- 图片按需解码（`Image.bytes()`），避免每次渲染都解 Base64 造成卡顿

## 📤 导出实现（不依赖 WebView）

导出走一条**确定性管线**，因此不会出现空白文档：

```
笔记内容 ──► DocParser ──► List<DocBlock> ──┬──► PdfWriter  ──► PDF（原生 Canvas 绘制）
（Markdown / 原生 HTML）                     ├──► WordWriter ──► DOCX（WordprocessingML）
                                            └──► 纯文本     ──► 分享用文本
```

- `DocModel.kt` — 统一文档模型 + Markdown / HTML 解析（行内样式、表格、列表、图片）
- `PdfWriter.kt` — Canvas 绘制：分级标题、加粗/斜体、列表、引用、代码块底色、表格线框、图片、自动分页与页码
- `WordWriter.kt` — 生成标准 OOXML：`w:p` / `w:r` / `w:b` / `w:sz` / `w:tbl` / `w:drawing`（图片内嵌 media）
- `ExportUtils.kt` — 纯文本剥离 + 写入系统「下载/MGMemo」（Android 10+ 走 MediaStore，无需权限）

## 🔄 应用内更新（GitHub Release）

设置页「软件更新」区块，读取 GitHub Release 的最新 tag 与 APK 附件：

- **版本比较**是纯函数（`UpdateChecker.compareVersions`）：`2.10 > 2.9`、缺段按 0 补齐、带 `v` 前缀无影响
- **网络按可用性降级**：先直连 `api.github.com`，失败则走 `gh-proxy.com` 镜像（国内实测直连常为 000）
- **下载**同样镜像优先 + 直连兜底，落盘后校验 `PK` 魔数，避免把错误页当安装包
- **安装**通过 FileProvider（`cache/updates/`）唤起系统安装器，需要 `REQUEST_INSTALL_PACKAGES` 权限
- 进设置页会静默检查一次：没网 / 已最新都不打扰，只有发现新版本才显示卡片

## 📦 构建

```bash
git clone https://github.com/MGXD-cheng/mgmemo.git
cd mgmemo
./gradlew assembleDebug
```

### 环境要求

- JDK 17+
- Android SDK 35

## 📱 安装

下载最新 APK 从 [Releases](https://github.com/MGXD-cheng/mgmemo/releases)，允许「未知来源」安装后即可使用。

## 📄 打开方式

在文件管理器中点击 `.md` / `.markdown` / `.txt` 文件 → 选择「MGMemo」打开，自动导入为笔记。

## 📝 许可证

MIT License © 2025 MGXD-cheng

---
*Made with ❤️ and Jetpack Compose*