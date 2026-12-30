# 易病历 EasyCase 0.4.9-beta(20261230013) — 测试版（beta）

版本号：0.4.9-beta(20261230013)
更新内容：
【优化】DeepSeek-OCR 官方预设与 DeepSeek API 合并：官方 DeepSeek-OCR 与 DeepSeek API 使用相同模型名称与 OpenAI 兼容接口，现合并为同一 DeepSeek 预设（api.deepseek.com/v1，deepseek-chat），与 AI 助手共用配置与 API Key；本地 vLLM 预设单独保留。
【优化】液态玻璃开关：透明玻璃轨道与滑块，开启状态主色更明显；切换时滑块弹簧拉伸为小液珠并伴随水波扩散动画。
【优化】主页底部导航条与病历导航条后方增加轻微阴影；主页液态胶囊左右与页面卡片对齐（16dp），选中液珠与图标精确居中对齐。
【优化】病历导航条加宽：单字导航条与完整导航栏更宽；液态玻璃下悬浮图标、单字导航、完整导航均为透明边缘玻璃样式，选中位置带弹簧缩放入场与水波扩散的小液珠高亮。
【新增】版本与更新中可查看当前版本的更新内容。
说明：本版本为测试版（beta），正式版保持 0.4.8(20261230011)；主要界面改动在 Android，Windows 同步版本号。

## 详细说明

### 1. DeepSeek-OCR 官方预设与 DeepSeek API 合并（优化）
- 官方 DeepSeek-OCR 与 DeepSeek API 使用相同模型名称及 OpenAI 兼容接口，OCR 预设中合并为「DeepSeek · 官方 API（与 AI 助手合并）」：`https://api.deepseek.com/v1`，模型 `deepseek-chat`，直接使用 DeepSeek 开放平台的 API Key。
- 本地 vLLM / 自建部署预设单独保留为「DeepSeek-OCR · 本地 vLLM / 自建」（`deepseek-ai/DeepSeek-OCR`）。
- OCR 仍按 DeepSeek-OCR 官方提示词 Free OCR / `<|grounding|>Convert the document to markdown.` 调用并清理坐标标签。

### 2. 液态玻璃开关（优化）
- 液态玻璃材质下设置页所有开关改为透明玻璃轨道 + 透明圆形滑块；开启状态轨道与滑块主色更明显（约 34% / 26% 主色叠加）。
- 切换时滑块以弹簧动画移动并横向拉伸（小液珠），同时水波环向外扩散消退；经典纯色与毛玻璃保持原样式。

### 3. 底部导航与病历导航栏（优化 / 修复）
- 主页底部导航条（液态玻璃与毛玻璃）后方增加轻微柔和阴影；病历导航栏（悬浮图标、单字导航条、完整导航栏）后方增加 3–4dp 轻阴影。
- 主页液态胶囊左右边距由 18dp 调整为 16dp，与页面卡片对齐。
- 修正选中液珠/水波环的水平偏移：按底部导航实际内边距 6dp 与项间距 2dp 计算每个导航项中心，使液珠与图标文字精确居中对齐。
- 病历导航条加宽：单字导航项宽 28dp→34dp（文字 14sp），完整导航栏宽 108dp→124dp，小项面板相应右移 136dp。

### 4. 界面说明清理（修复）
- 版本号旁不再显示任何开发者模式开启提示或剩余点击次数提示。
- 「版本与更新」页可查看当前版本更新内容；关于页仅显示版本信息。

## 测试与验证
- Android `:app:testDebugUnitTest`：**29 项全部通过**，`:app:assembleRelease` 构建成功。
- Windows `CoreCheck`：**27 项全部通过**；Windows Release x64 构建与自包含发布成功（529 个文件）。

## 下载

| 平台 | 文件 | 说明 |
| --- | --- | --- |
| Android 8.0+ | `easycase-0.4.9-beta-android.zip` | ZIP 内含 `easycase-0.4.9-beta.apk`（58,360,185 字节） |
| Windows 10/11 x64 | `easycase-0.4.9-beta-windows-x64.zip` | 自包含运行时，解压后运行 `EasyCase.exe`（529 个文件） |

校验值：

| 文件 | 大小（字节） | SHA-256 | MD5 |
| --- | --- | --- | --- |
| `easycase-0.4.9-beta-android.zip` | 34,455,897 | `fa18a8f470dfe15790363e4971604367741464381b84a4ba3e6479e9d5c36eb9` | `543228f76a35942ad5304f2e9b4f41b0` |
| `easycase-0.4.9-beta-windows-x64.zip` | 95,719,037 | `f8989948e95179f2b4100b93dc49183d039d5206cf493eeabf2f0173cd0bebcd` | `de458355c757ce18c7e25e132619835d` |

说明：本版本为测试版（beta），仅更新测试版渠道；正式版保持 0.4.8(20261230011)。
