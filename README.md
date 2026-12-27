# 易病历 EasyCase

面向医学生与规培医师的**病历采集、书写训练与 AI 质控工具**。先开发 Android 与 Windows 两端（未来可扩展到 iOS / macOS），共享同一套科室模板、病历数据格式、审核规则与 AI 协议。

- 当前版本：`0.1.0(20261227001)`（统一格式：`主版本.次版本.修订(YYYYMMDD当日序号)`）
- 源码仓库：<https://github.com/TheTianQiong/EasyCaseForMedicalStudent>
- 发布页：<https://release.878624.xyz/easycase>
- GitHub Release：<https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/tag/v0.1.0>
- 应用 ID：`easycase`

## 下载

| 平台 | 缤纷云（主源，推荐） | GitHub（镜像源） | 说明 |
| --- | --- | --- | --- |
| Android 8.0+ | [easycase-0.1.0-android.zip](https://software-release.s3.bitiful.net/easycase/easycase-0.1.0-android.zip) | [GitHub 下载](https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/download/v0.1.0/easycase-0.1.0-android.zip) | ZIP 内含 `easycase-0.1.0.apk`，解压后安装 |
| Windows 10/11 x64 | [easycase-0.1.0-windows-x64.zip](https://software-release.s3.bitiful.net/easycase/easycase-0.1.0-windows-x64.zip) | [GitHub 下载](https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/download/v0.1.0/easycase-0.1.0-windows-x64.zip) | 自包含运行时，解压后运行 `EasyCase.exe` |

校验值见 [`release/checksums.json`](release/checksums.json) 与发布说明 [`docs/release-notes-0.1.0.md`](docs/release-notes-0.1.0.md)。标准病历导出示例：[PDF](docs/samples/easycase-sample-record.pdf)、[多页 PDF](docs/samples/easycase-sample-record-multipage.pdf)、[PNG 长图](docs/samples/easycase-sample-record.png)。

> ⚠️ 本工具用于医学教学与病历书写训练，**不替代医院电子病历系统、上级医师诊疗决策及临床规范**。AI 生成内容可能不准确，必须逐项核实后使用；临床警示仅作提醒，危急情况请立即按临床规范处置。

---

## 功能总览

| 模块 | 说明 |
| --- | --- |
| 12 个科室模板 | 内科通用、呼吸内科、心血管内科、消化内科、神经内科、内分泌科、普外科、骨科、妇科、产科、儿科、急诊科；每个模板有专属的专科问诊、专科查体、辅助检查提示、红旗预警、鉴别诊断思路与质控要点 |
| 病史采集 | 患者基本信息、主诉、现病史、既往史、个人史、婚育史/月经史、家族史及科室结构化问诊；**引导式现病史采集**按“起病与诱因 → 主要症状 → 伴随症状 → 诊治经过 → 一般情况”填写后一键合成草稿 |
| 问诊清单 | 类似 Mini-CEX / OSCE 自查表，按分组勾选重点与常规条目；勾选状态仅本机保存、不进入病历正文，未确认的重点条目会进入自动检查提醒 |
| 体格检查 | 生命体征（T/P/R/BP/SpO₂，身高体重自动计算 BMI）、一般情况及系统查体；科室专属查体；**一键正常** + 快捷异常短语追加；清空本节二次确认 |
| 离线自动检查 | 必填项/患者基本信息完成度、生命体征异常（参考范围）、主诉缺少持续时间、现病史过简、重点问诊未确认、**科室红旗规则**（支持否定词识别，如“无胸痛”不触发） |
| AI 助手 | 自备 API Key（OpenAI 兼容接口）：**审核病历**、**补全空白**、**润色文字**、**病历问答**；结果按字段给出可逐项/一键应用的修改建议（均需人工核对）；支持 DeepSeek、通义千问、智谱 GLM、Kimi、自定义 |
| 拍照识病历 | Android：ML Kit 离线中文 OCR + 系统相机/相册；Windows：系统 OCR（中文语言包）+ 摄像头/图片文件；识别文字可校对，再交给 **AI 整理并完善病历**（映射到主诉/现病史/既往史/查体/诊断等字段），或一键填入现病史 |
| 标准病历导出 | **PDF（A4 多页）** 与 **PNG 长图**：标题「入院记录」、患者信息栏、分章节内容、页眉（续页）/页脚页码、记录者签名与日期；另支持纯文本复制/分享、结构化 `.json` 导出与全量备份/导入，可在 Android 与 Windows 间互导 |
| 版本与更新 | 稳定版（stable）/ 测试版（beta）渠道可切换；启动时自动检查更新可开关；下载 ZIP → 校验 SHA-256 → 安装（Android 解压 APK 调起安装器；Windows 自替换脚本重启）；同时提供 S3 主源与 GitHub 镜像源 |

## 界面预览

| Android | Windows |
| --- | --- |
| ![Android 首页](docs/screenshots/android-home.png) | ![Windows 工作台](docs/screenshots/windows-home.png) |
| ![Android 病历编辑](docs/screenshots/android-editor.png) | ![Windows 病历编辑与 AI 抽屉](docs/screenshots/windows-editor.png) |
| ![Android 自动检查与 AI 助手](docs/screenshots/android-ai-check.png) | ![Android 问诊清单](docs/screenshots/android-checklist.png) |
| ![Android 拍照识别文字](docs/screenshots/android-ocr.png) | ![标准病历导出版式预览](docs/screenshots/standard-record-preview.png) |

## 仓库结构

```
EasyCaseForMedicalStudent/
├─ shared/
│  ├─ catalog/catalog.json       # 唯一事实来源：12 个科室模板、问诊清单、红旗规则、AI 预设、引导式采集提示
│  └─ schema/                    # 数据格式 / AI 协议 / 模板规范说明
├─ tools/
│  ├─ build_catalog.py           # 生成并校验 catalog.json，同步到两端 assets
│  ├─ catalog_common.py          # 通用病历模块（主诉/现病史/既往史/体格检查/诊疗计划等）
│  ├─ catalog_templates_a.py     # 内科 6 个科室模板
│  ├─ catalog_templates_b.py     # 外科/骨科/妇产/儿科/急诊 6 个科室模板
│  ├─ make_icon.py               # 生成 Windows 图标
│  ├─ upload_s3.py               # 缤纷云 S3 上传（凭证通过环境变量 S3_AK / S3_SK 提供，不写入仓库）
│  └─ win_shot.ps1 / win_click.ps1  # Windows 桌面自动化截图/点击辅助脚本
├─ android/                      # Kotlin + Jetpack Compose + Material 3（包名 app.easycase）
├─ windows/
│  ├─ EasyCase/                  # C# + WinUI 3（x64，非打包，自包含运行时）
│  └─ tools/{CoreCheck,OcrProbe} # 核心规则/版式渲染测试与 Windows OCR 诊断工具
├─ docs/                         # 架构、数据格式、AI 协议、发布说明
├─ release/                      # 打包产物与校验值（checksums.json）
└─ version.properties            # 统一版本号：versionName + buildNumber
```

## 快速开始

### 1. 修改模板并重新生成 catalog

```bash
python tools/build_catalog.py
```

脚本会校验字段/问诊/红旗规则并同时写入：

- `shared/catalog/catalog.json`
- `android/app/src/main/assets/catalog.json`
- `windows/EasyCase/Assets/catalog.json`

### 2. Android（需要 JDK 17+、Android SDK 37、Gradle 9.6.1）

```bash
cd android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
# 产物：android/app/build/outputs/apk/release/app-release.apk
```

- 依赖包含 ML Kit 中文文字识别（`com.google.mlkit:text-recognition-chinese:16.0.1`，模型内置，离线可用，APK 因此约 55 MB）。
- API Key 使用 Android Keystore（AES-GCM）加密后保存在本机 SharedPreferences。
- 标准病历 PDF/PNG 在 Android 10+ 通过 MediaStore 直接保存到 `下载/EasyCase`（无需存储权限），更低版本保存到应用外部下载目录。

### 3. Windows（需要 .NET 9 SDK 与 Windows App SDK 2.5.1）

```bash
cd windows/tools/CoreCheck && dotnet run -c Release   # 核心测试（含标准病历 PDF/PNG 渲染测试）
cd ../../EasyCase
dotnet build EasyCase.csproj -c Release -p:Platform=x64
```

自包含发布（分发给未安装 .NET / Windows App SDK 的用户）：

```bash
dotnet publish EasyCase.csproj -c Release -p:Platform=x64 -r win-x64 --self-contained true -o publish/win-x64
# 关键一步：publish 输出不会自动带上编译后的 XAML 资源，需要从 build 输出复制
cp bin/x64/Release/net9.0-windows10.0.26100.0/{App,MainWindow,Styles}.xbf bin/x64/Release/net9.0-windows10.0.26100.0/EasyCase.pri publish/win-x64/
mkdir -p publish/win-x64/Pages && cp bin/x64/Release/net9.0-windows10.0.26100.0/Pages/*.xbf publish/win-x64/Pages/
rm -f publish/win-x64/EasyCase.pdb
```

> 实测：不复制 `.xbf` / `EasyCase.pri` 的自包含 publish 会在启动时于 `Microsoft.UI.Xaml.dll` 崩溃；复制后 `EasyCase.exe` 可独立运行。

## AI 配置与隐私

- 入口：`设置 → AI 助手`，选择服务商（预设 DeepSeek / 通义千问 / 智谱 GLM / Kimi / 自定义），填写 Base URL、模型名与 API Key，可“测试连接”。
- 请求仅使用 `POST {BaseURL}/chat/completions`（非流式，temperature 建议 0.1–0.3）。
- **发送给 AI 的内容不包含**：患者姓名、出生地、现住址、实习医院/科室/病区、床号、记录者；仅包含性别、年龄、职业、婚姻、病历字段文本、模板质控要点与问诊清单完成情况。
- API Key：Windows 用 DPAPI（当前用户）写入 `%LOCALAPPDATA%\EasyCase\secrets.dat`；Android 用 Keystore AES-GCM 保存。**Key 不写入备份、不进入日志、不会提交到仓库**。
- 未配置 API Key 时，所有本地功能（模板、问诊清单、自动检查、OCR、标准病历 PDF/PNG 导出）均可正常使用，AI 按钮会提示去配置。

## 版本号与更新

- 统一格式：`主版本.次版本.修订(YYYYMMDD当日序号)`，例如 `0.1.0(20261227001)`；版本源为 `version.properties`。
- Android：`versionName=0.1.0`，`BuildConfig.BUILD_NUMBER=20261227001`；`versionCode = YYYYMMDD×100 + 当日序号`（如 `2026122701`，满足 Android ≤ 2,100,000,000 的限制）。
- Windows：`UpdateService.CurrentVersion/CurrentBuild` 与 `.csproj` 的 `InformationalVersion` 保持一致。
- 更新检查：`GET https://release.878624.xyz/api/v1/check?app=easycase&platform=android|windows&channel=stable|beta&currentVersion=0.1.0&currentBuild=20261227001`（可从“工作台 / 设置 → 版本与更新”切换正式版/测试版并开关启动自动检查）。
- 客户端行为：下载更新 ZIP → 校验 SHA-256 → Android 解压 APK 并调起系统安装器（需允许“安装未知应用”）；Windows 解压后由 PowerShell 脚本等待进程退出、robocopy 覆盖当前程序目录并重启（病历数据位于 `%LOCALAPPDATA%\EasyCase`，不受影响）。
- 发布物（缤纷云禁止直接下载 APK，故 Android 以 ZIP 分发）：
  - `release/easycase-0.1.0-android.zip`（内含 `easycase-0.1.0.apk`）
  - `release/easycase-0.1.0-windows-x64.zip`（解压后运行 `EasyCase.exe`）
- 下载源：缤纷云 S3（`https://software-release.s3.bitiful.net/easycase/…`）为主源，GitHub Release 为镜像源，发布页 `/easycase` 同时展示。详见 [docs/RELEASE.md](docs/RELEASE.md)。

## 文档

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 双端架构、模块划分、共享规则与后续 iOS/macOS 方案
- [docs/DATA_FORMAT.md](docs/DATA_FORMAT.md) — 模板 catalog、病历记录、导入导出与标准病历版式
- [docs/AI_PROTOCOL.md](docs/AI_PROTOCOL.md) — AI 请求/JSON 响应协议、脱敏规则与各模式提示词
- [docs/RELEASE.md](docs/RELEASE.md) — 打包、校验值、S3/GitHub 发布与 Release-Pages 配置
- [docs/release-notes-0.1.0.md](docs/release-notes-0.1.0.md) — 0.1.0 发布说明（与 GitHub Release / 发布页文案一致）

## 已知限制与后续方向

- AI 审核/补全/润色/整理的质量取决于所用模型；请优先选择支持稳定 JSON 输出的对话模型，并始终人工核对后再用于学习或临床文书。
- Windows OCR 依赖系统“中文(简体)”OCR 可选功能；若未安装，可在系统设置中添加，或改用手机拍照识别后导出 JSON / 直接复制文字。
- 标准病历 PDF 为“版式化图像 PDF”（每页 144 dpi 图像，保证中文打印效果一致），搜索/复制正文请使用纯文本复制或源数据；若后续需要可选择文本的 PDF，可替换为 WebView2 打印或 SkiaSharp 方案。
- 目前为本地单机存储 + 文件互导，未包含云同步/账号系统；未来 iOS / macOS 可复用 `shared/catalog/catalog.json`、导入导出 JSON 与 AI 协议，原生实现 UI 与本地存储即可（iOS SwiftUI / macOS SwiftUI 或 AppKit）。
