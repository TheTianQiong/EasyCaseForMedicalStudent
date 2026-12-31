# 架构设计

## 1. 目标与约束

- 目标用户：医学生、实习/规培医师；核心场景是**床旁/问诊现场快速采集**与**回到电脑前整理成规范大病历**。
- 首期平台：Android（手机，Compose + Material 3）与 Windows（桌面，WinUI 3）。
- 不要求服务器即可完成全部本地功能；AI 与更新检查是可选网络能力，均为直连用户/项目自己的服务。
- 科室差异大，模板必须可配置；两端必须读取同一份模板与规则，避免“安卓一套、电脑一套”。

## 2. 总体结构

```
                    shared/catalog/catalog.json  (唯一事实来源)
                 /               |                  \
      Android assets          Windows Assets       tools/build_catalog.py
            |                       |                       ^
   Kotlin RecordEngine      C# RecordEngine         Python 模板构建器
   Kotlin AiPrompts/Parser  C# AiPrompts/AiParser  (12 个科室模板)
   Compose UI (MD3)         WinUI 3 代码构建 UI
            \                      /
         .ecase.json / backup.json 文件互导
            /                      \
   MediaStore PDF/PNG       GDI+ → JPEG → 内置 PDF 1.4 写入器 / PNG 长图
```

- **不引入共享运行时**：Android 与 Windows 各自原生实现，但 `RecordEngine`（进度、自动检查、红旗匹配、文本导出、导入解析）和 `AiPrompts/AiParser` 逐函数镜像，并由相同测试用例（`android/app/src/test/.../CoreTest.kt` 与 `windows/tools/CoreCheck/Program.cs`）约束。
- 模板内容差异全部收敛在 `catalog.json`：通用模块由 `tools/catalog_common.py` 复用，科室差异通过字段/清单/规则/查体追加实现；新增科室只需在 Python 模板文件中增加一个函数并运行 `python tools/build_catalog.py`。

## 3. 数据与规则模型

- `Template → SectionDef → FieldDef`：字段类型 `text / textarea / select / multi / number / date / computed`；`computed`（如 BMI）不入库，由身高体重实时计算。
- 每份病历 `CaseRecord`：固定 `patient` 基本信息 + `values: {fieldId: string}` + `checklist: {itemId: true}` + `status(draft/completed)` + 时间戳。
- 引导式采集值写入 `values` 的 `_guide.*` 键：不计入进度/导出/审核/AI 上下文；合成时才写入 `hpi.story`。
- `RecordEngine.Progress`：患者基本信息（姓名/性别/年龄）+ 模板必填字段；女性专属字段（`appliesTo=female`）对男性自动跳过。
- `RecordEngine.LocalReport`：
  1. 必填项缺失（`warning`，含字段 ID，可点击定位）；
  2. 生命体征超出参考范围（`warning`）；
  3. 科室红旗规则 + 生命体征危急提醒（`critical`）；红旗匹配为“任一关键词被肯定提及，且 `requires` 中所有关键词被肯定提及”，并在关键词前 6 个字符内识别否定词（无/未/否认/不伴/无明显…）；
  4. 重点问诊清单未确认（`info`，同时生成“建议追问”）；
  5. 主诉缺少持续时间、现病史过短/要素不足（质量提示）。
  - 评分（0–100）= 75×必填完成率 + 15×重点问诊完成率 + 10×质量检查通过率；仅反映完成度与规范性，不替代 AI 审核。

## 4. Android 端

- 包名 `app.easycase`，`minSdk 26`，`targetSdk 37`；单 Activity + Compose，状态集中在 `AppViewModel`（`StateFlow<AppState>`）。
- 主要文件：
  - `core/RecordEngine.kt`、`core/AiClient.kt`、`core/AiPrompts.kt`、`core/MedicalDocument.kt`、`core/OcrHelper.kt`、`core/UpdateClient.kt`、`core/LocalStore.kt`
  - `ui/HomeScreen.kt`、`ui/TemplatesScreen.kt`、`ui/EditorScreen.kt`、`ui/AiSheet.kt`、`ui/SettingsScreen.kt`、`ui/UpdateSheet.kt`、`ui/AppRoot.kt`
- 交互：
  - 首页：概览、12 科室快速开始、搜索、删除确认、导入/备份；
  - 编辑页：顶部进度 + 撤回/导出入口、“病历内容 / 问诊清单”两个页签；患者基本信息可折叠；各章节卡片支持快捷短语、“一键正常”（有内容时二次确认）、清空本节（确认）、引导式采集；
  - 顶部 ✨ 打开 AI 底部抽屉（审核/补全/润色 + 病历问答），“点击定位”跳转到对应章节/字段；
  - 拍照识病历：`ActivityResultContracts.TakePicture`（FileProvider 临时文件）+ `GetContent("image/*")` → ML Kit `text-recognition-chinese` → 可编辑文本 → AI 整理（mode=`ocr`）或填入现病史。
- 存储：`filesDir/easycase/cases.json`（原子写入 + 350 ms 防抖保存，`onPause/onStop` 立即落盘）；AI 设置与更新渠道在 SharedPreferences；API Key 由 Android Keystore AES-GCM 加密。
- 标准病历导出：`MedicalDocumentBuilder` 生成块结构 → `MedicalDocumentRenderer`：
  - PDF：`android.graphics.pdf.PdfDocument`，A4 595×842 pt，多页；字体为系统 sans-serif（中文 Noto Sans CJK），矢量文本；
  - PNG：Canvas 以 2× 绘制（1191×1684 px/页），多页纵向拼接成长图（浅灰底 + 24 px 间隔）；
  - 保存：Android 10+ 走 MediaStore `Downloads/EasyCase`，无需存储权限；API 26–28 写入应用外部下载目录。
- 更新：`UpdateClient.check(channel)` → 返回信息进入 `UpdateSheet`；下载 ZIP → SHA-256 校验 → 解压 APK → FileProvider + `ACTION_VIEW` 调起系统安装器；需要 `REQUEST_INSTALL_PACKAGES` 权限并由用户允许“安装未知应用”。

## 5. Windows 端

- 项目 `windows/EasyCase`：`net9.0-windows10.0.26100.0`，`UseWinUI=true`，非打包（`WindowsPackageType=None`），`WindowsAppSDKSelfContained=true`，x64；主窗口 1600×960 DIP（按窗口 DPI 换算为物理像素并居中，自动适配 150% 缩放屏幕）。
- UI 采用代码构建（XAML 仅作为页面壳），共享 `Styles.xaml`（浅/深色主题令牌）与 `Ui.cs`（卡片、标签、输入框、`WrapPanel`、对话框、文件选择器等）。
- 主要文件：
  - `Core/RecordEngine.cs`、`Core/AiClient.cs`、`Core/AiPrompts.cs`、`Core/MedicalDocument.cs`、`Core/MedicalDocumentRenderer.cs`、`Core/UpdateService.cs`、`Core/AppStore.cs`、`Core/SecretProtector.cs`
  - `Pages/DashboardPage`、`Pages/TemplatesPage`、`Pages/EditorPage.xaml.cs`（表单）、`Pages/EditorPage.Ai.cs`（AI 抽屉）、`Pages/EditorPage.Ocr.cs`（拍照/OCR）、`Pages/SettingsPage`
  - `UpdateDialog.cs`、`MainWindow.xaml(.cs)`、`App.xaml(.cs)`
- 编辑器布局：
  - 左侧目录（216 DIP）：患者信息 + 13 个章节完成度，点击滚动定位；
  - 主区域：病历内容 / 问诊清单 切换，表单占满剩余宽度；
  - **AI 助手为右侧滑出抽屉（560 DIP）**，点击遮罩或“收起 AI 面板”关闭，不挤压病历表单；进入编辑器时隐藏 NavigationView 的汉堡按钮，只保留页面返回按钮，避免位置冲突。
- 字段同步：`FieldBinding` 维护 `TextBox` 或 chip 面板，外部修改（快捷短语、一键正常、清空、AI patch、OCR 填入）与用户输入都走同一套更新/刷新逻辑，避免全页重建导致焦点丢失；输入停顿 550 ms 后增量刷新自动检查面板。
- 存储：`%LOCALAPPDATA%\EasyCase\cases.json`、`settings.json`、`secrets.dat`（DPAPI）。450 ms 防抖保存；窗口关闭时 Flush。
- 标准病历导出：GDI+ 以 300 dpi 渲染每页（2480×3508 px，`System.Drawing.Common 9.0.0`）：
  - PNG：逐页渲染并直接绘制到整张长图画布（避免同时持有全部页面位图，降低峰值内存）；
  - PDF：每页编码为 JPEG（质量 95）后由内置 PDF 1.4 写入器封装为 595.28×841.89 pt 的 A4 多页 PDF（图像 2480×3508，无需嵌入字体，规避中文字体授权与乱码问题）；
  - 版式与 Android 版保持一致（宋体、双横线标题、患者信息栏、标准章节合并、首行缩进、行首避头点、续页页眉、居中页码、医师签名与日期同页）。
- 拍照识病历：`CameraCaptureUI`（失败自动回退图片选择器）或 `FileOpenPicker` → `Windows.Media.Ocr`（优先 `zh-Hans-CN`）→ 去除 Windows OCR 在汉字间插入的空格并归一化部分标点 → 可编辑文本对话框 → “AI 整理并完善病历”或“填入现病史”。
- 更新：`UpdateService`（Release-Pages 检查/下载/校验/解压/启动更新脚本）+ `UpdateDialog`（进度条、错误重试、强制更新不显示“稍后”）+ `SettingsPage` 中的渠道/自动检查设置。

## 6. 扩展 iOS / macOS 的建议

1. 继续以 `shared/catalog/catalog.json` 为模板来源，直接打包进 App Bundle；
2. 用 Swift 重写 `RecordEngine` / `AiPrompts` / `MedicalDocumentBuilder`，复用本文档与 `docs/AI_PROTOCOL.md` 的协议；单元测试沿用同一份测试用例；
3. iOS 使用 SwiftUI（含 `PhotosPicker` + `VNRecognizeTextRequest` 离线 OCR + `UIGraphicsPDFRenderer`/`ImageRenderer` 导出）；macOS 可用 SwiftUI 菜单栏与三栏 `NavigationSplitView`；
4. 更新检查复用同一 `/api/v1/check?app=easycase&platform=ios|macos&channel=…`，发布页已支持 `ios/macos` 平台；iOS 需以 ZIP 内含 IPA（或 TestFlight 链接）分发。
5. 文件互导格式 `.ecase.json` 与 `easycase.backup` 保持不变，三端可互通。

## 7. 0.2.0 新增能力

- **外观主题**：
  - Android `ui/Theme.kt`：`ThemeColorPresets` 定义 7 个预设种子色与 `system`；`schemeFromSeed(seed, dark)` 从种子色混合生成 primary / container / secondary 等色调并保留中性表面；`system` 在 Android 12+ 调用 `dynamicLightColorScheme/dynamicDarkColorScheme`（壁纸取色），低版本回退青黛。`EasyCaseTheme(themeMode, colorId)` 通过 `LocalAppDarkTheme` 向 `CriticalColor()` 等语义色提供当前明暗，不再直接依赖系统深色状态。
  - 系统栏与黑条修复：`AppRoot.kt` 中 `SystemBarsEffect` 根据应用明暗设置 `isAppearanceLightStatusBars/NavigationBars`、透明状态/导航栏、`window.isNavigationBarContrastEnforced=false`、`isStatusBarContrastEnforced=false`、窗口背景色；`themes.xml` 增加 `enforceNavigationBarContrast=false` 与 `windowLightNavigationBar`；Scaffold 内容使用 `.padding(padding).consumeWindowInsets(padding).imePadding()` 避免键盘 insets 重复/残留。黑条根因是透明导航栏的自动对比度遮罩在键盘收起后仍残留，以及 insets 未被消费。
  - Windows `ThemeManager.cs`：`BuildPalette(dark, seed)` 生成亮/暗两套调色板（主色、容器色、次级色及全部中性色），`Ui.Brush(key)` 改为 `ThemeManager.ResolveBrush(key)`，不依赖 `Application.RequestedTheme`；`MainWindow.ApplyTheme(theme, colorId)` 设置 `RootGrid.RequestedTheme`、刷新调色板、同步 `Styles.xaml` 合并字典（供 ContentDialog 等弹窗使用）与标题栏按钮颜色；`system` 色读取 `UISettings.GetColorValue(UIColorType.Accent)`。
- **设置大项化**：Android `SettingsScreen` 用 `SettingsCategory` 枚举生成 9 个大项卡片，详情页顶部返回箭头 + `BackHandler` 收起；Windows `SettingsPage` 用 `_category` 状态在 `Build()` 中切换 Hub / Detail，详情页返回按钮回到 Hub。
- **用户使用条款**：唯一文本源 `shared/legal/terms.json`（19 节，版本 2026-12-27）；`tools/build_catalog.py` 校验并复制到两端资源。Android 启动后若 `termsAccepted == false` 显示全屏 `TermsGate`（滚动词条 + 勾选后启用同意按钮，不同意弹窗退出）；Windows 在 `App.StartupAsync` 等待窗口 `XamlRoot` 就绪后显示 `TermsUi.EnsureAcceptedAsync` 的 ContentDialog（自适应宽度换行，`ContentDialogMaxWidth` 加宽，不裁切文字）。
- **AI 现病史智能问诊**：两端新增 `consult` 模式（见 `AI_PROTOCOL.md`）。问答记录持久化在 `record.values["_consult.log"]`（JSON 数组，`ConsultLog` 编解码），以 `_` 开头因此不参与进度、红旗证据、导出与 AI 上下文。Android `AppViewModel` 管理 `consultStep/consultBusy/consultError`，`EditorScreen.HpiConsultPanel` 渲染步骤、选项、数值/文本回答（`inputType=number|decimal` 自动使用数字键盘并附加单位）、小结与草稿，写入现病史前若已有内容二次确认；Windows 见 `Pages/EditorPage.Consult.cs`（相同交互，回答框支持语音输入，布局重建保持滚动位置）。
- **数字病程输入**：`RecordEngine` 新增 `_guide.onsetNum` / `_guide.onsetUnit`，`composeHpi` 将「数字+单位+前」与 `_guide.onset` 自由文本组合（向后兼容旧值）；两端引导式采集面板均改用数字输入框（数字键盘/数字过滤）+ 单位 chips。
- **在线 OCR 与语音输入**：协议见 `AI_PROTOCOL.md` 第 6 节。Android `core/AiTools.kt`（`OnlineOcrClient.prepareJpeg` 压缩至 1600px/JPEG 85 → 视觉 `chat/completions`；`VoiceClient` multipart `/audio/transcriptions`；`VoiceRecorder` MediaRecorder M4A）与 `ui/VoiceInput.kt`（`VoiceInputChip`：系统 `RecognizeIntent` 或录音上传，追加文本）；拍照识病历面板增加离线/在线引擎切换与“用当前引擎重识上一张”。Windows `Core/AiTools.cs`（System.Drawing 缩放 JPEG、HttpClient 视觉 OCR 与语音转写）与 `Core/WaveRecorder.cs`（winmm waveIn 16kHz/16bit 单声道 WAV）及 `Pages/EditorPage.Voice.cs`（系统 `SpeechRecognizer` 或 WaveRecorder + 在线转写）；OCR 对话框提供引擎选择，在线失败可确认改用离线重试。密钥分别存储：Android Keystore 别名 `easycase_ocr_key_v1`/`easycase_voice_key_v1`，Windows `ocr-secret.dat`/`voice-secret.dat`（DPAPI）。
- **WebDAV / S3 同步**：Android `core/SyncClient.kt` / Windows `Core/SyncClient.cs` 一一镜像。
  - `SyncLogic.mergeRecords`：按 `id` 合并，`updatedAt` 较新者胜出，不删除远端记录；`resolveSettings`：设置文档按整体 `updatedAt` 最后写入胜出，时间戳缺失时采用远端；内容相同则为「一致」。
  - `RemoteSyncClient`：WebDAV 使用 Basic Auth，`MKCOL` 逐级建房目录（接受 201/405/301/302），PUT/GET/DELETE，测试连接写入探针并读回校验；S3 兼容服务使用 AWS SigV4（`host;x-amz-content-sha256;x-amz-date`，SHA-256 载荷哈希，HMAC 派生密钥），支持虚拟主机与路径风格（Path-style/本地地址自动路径风格），同样通过探针 PUT/GET/DELETE 测试。
  - 远端文件：`records.json`（`BackupEnvelope`）与 `settings.json`（`SyncSettingsDoc`）；`SyncableSettings` 可含 `aiApiKey/ocrApiKey/voiceApiKey/apiKeysIncluded`（仅当同步配置 `syncApiKeys=true` 时写入）；应用远端设置时仅当 `apiKeysIncluded=true` 才更新本机加密密钥。同步凭证不进入远端文件。
  - 存储：Android SharedPreferences + Keystore（同步密钥别名 `easycase_sync_v1`）；Windows `sync.json` + DPAPI `sync-secrets.dat`。Android `AppViewModel.syncNow/testSync` 与 Windows `SettingsPage.SyncNowAsync/TestSyncAsync` 负责探测/同步与刷新；两端启动时若开启自动同步则静默执行一次。
- **电脑 → 手机扫码同步设置**：`QrSync`（`core/QrSync.kt` / `Core/QrSync.cs`）模型 `QrPayload{v,k,t,s}` + 紧凑字段 `QrSettingsData`（tm/tc/ap/au/am/at/uc/ac/op/ou/om/vp/vu/vm/sp/wu/wn/wd/se/sr/sb/sx/sl/rr/rs/ra/sk/ak/ok/vk/wp/ka/ks），JSON 经 gzip + Base64URL（无填充）编码并加前缀 `ECASE1:`。Windows 使用 QRCoder 1.6.0 生成 PNG（ECC L，8 px/模块，约 680×680）；二维码默认隐藏，点击「显示二维码」才生成，离开页面重置；默认 `includeSecrets=true` 写入 AI/OCR/语音 Key 及 WebDAV 密码、S3 AK/SK（可取消勾选只同步非密钥设置）。Android 使用 ZXing core 3.5.3 从相机/相册图片离线识别（Hybrid/GlobalHistogram + 反色重试），也可直接粘贴同步码；`AppViewModel.applyQrSync` 合并应用非密钥设置与（若存在）密钥/凭证，未包含的字段保持本机值。

## 8. 0.3.0 新增能力

- **标准病历版式与 300 DPI 导出**：重写两端 `MedicalDocumentBuilder` / `MedicalDocumentRenderer`（Android `core/MedicalDocument.kt`、Windows `Core/MedicalDocument.cs` + `MedicalDocumentRenderer.cs`），按《病历书写基本规范》入院记录格式输出：宋体黑色正文、居中双横线标题、患者信息栏（新增 `ethnicity` 民族）、主诉/现病史（并入专科问诊 `*_focus`）/既往史/个人史/婚育史/月经史/家族史/体格检查（合并生命体征与 `pe`）/专科情况（合并所有 `*_exam`）/辅助检查/初步诊断/诊断依据/鉴别诊断/诊疗计划/自定义模块、医师签名与日期、续页「入院记录 + 姓名」页眉与居中页码。新增首行缩进 2 字符、多行按段落缩进、行首避头点、章节标题不与正文分离、签名两行不拆页。PNG 与 Windows PDF 页图均为 300 DPI（2480×3508 px/页），Android PDF 为矢量文本且 PNG 在内存不足时自动回退 200 DPI，Windows PDF JPEG 质量 95。
- **模板自定义模块**：新增纯逻辑 `core/CustomModules.kt` / `Core/CustomModules.cs`（CoreCheck 同步编译并测试）：`normalize` 规范化模块/字段 ID（`custom.<key>.fN`）、字段类型与选项；`merge` 将每模板自定义章节追加到有效 catalog（不修改内置 `catalog.json`）。持久化：Android `LocalStore` SharedPreferences `catalog.customModules` + `AppViewModel.baseCatalog/customModules/rebuildCatalog/saveCustomModule/deleteCustomModule`；Windows `AppStore` 的 `_baseCatalog/_customTemplateModules` + `custom-modules.json` + `SaveCustomModule/DeleteCustomModule`。UI：Android `TemplatesScreen` + 独立 `CustomModuleDialog.kt`（对话框内管理已有模块、快捷预设“案例摘要/学习收获/带教点评/空白模块”、字段编辑：名称/填写方式 text/textarea/number/decimal/select/multi/必填/提示/示例/单位/选项）；Windows `TemplatesPage` 切到页内管理视图（`OpenCustomManager/BuildCustomManager`），支持编辑/删除/快捷预设/字段增删与类型切换。自定义字段参与进度、本地检查、AI 上下文与标准病历导出（位于诊疗计划之后、签名之前）。
- **现病史示例 `{{num}}` 数字占位**：12 个模板的 `hpiSuggestions` 中所有数值型示例改为 `{{num}}`（如 `患者于{{num}}天前无明显诱因出现`、`持续{{num}}分钟/小时`）。两端 `RecordEngine` 新增 `NUM_TOKEN`/`NumToken`、`hasNumToken`/`HasNumToken`、`countNumTokens`/`CountNumTokens`、`displayTemplate`/`DisplayTemplate`（替换为 `（数字）`）、`numTokenUnitHint`/`NumTokenUnitHint`（正则识别占位后的 `小时/分钟/mmHg/℃/天/年…` 作为对话框单位）、`fillNumTokens`/`FillNumTokens`（按顺序替换）。Android `EditorScreen.SuggestionRow` 与 Windows `EditorPage.FillNumberTokensAsync` 点击含占位符的示例时弹出数字键盘依次收集每个数字（标题 `输入数字（i/total）`、带单位提示、限制数字/小数点长度），填入模板后按普通示例应用规则写入字段；字段占位符/提示与引导式步骤中同样显示 `（数字）`。
- **AI 智能问诊 `choice` 选项直接下一步**：提示词新增 `inputType="choice"` 语义（可直接作为回答的常见方向，placeholder 留空；需要补充内容的选项仍为 `text/number/decimal` 并带 `hint`）。解析器支持 `choice/quick/direct/select/boolean/yesno` 等别名与启发式（`text` 且 `hint`、`placeholder` 均为空 → `choice`）。Android `HpiConsultPanel` 与 Windows `EditorPage.Consult.cs` 为 choice 选项显示「直接下一步」标记，点击后直接以 `option.label` 调用 `consultSubmit`/`ConsultSubmitAsync`，不再显示输入框；其他选项保持“选中 → 填写 → 提交”。

### 0.3.1 版式微调（0.3.0 基础上）

- `DocBlock` 新增 `InfoGrid`（顶部基本信息两栏表格：左 46% / 右 54%，细竖线 + 底部细线）、`Inline`（左对齐 `**标题：**内容` 格式）、`Right`（整体居右块，块内左对齐）、`Vitals`（4 栏生命体征表格），`Section` 仅用于居中标题「体格检查 / 专科情况 / 辅助检查」；Android `MedicalDocument.kt` 与 Windows `Core/MedicalDocument.cs` + `MedicalDocumentRenderer.cs` 同步实现。
- 基本信息两栏内容：左栏姓名/性别/年龄/民族/婚姻/出生地/职业/现住址；右栏入院日期/记录日期/病史陈述者/可靠程度/科室·病区/床号/记录者。其后主诉、现病史（含 `*_focus`）、既往史、个人史、婚育史/月经史、家族史、诊断依据、鉴别诊断、诊疗计划、自定义模块均为单栏行内加粗标题段落；多字段值以 `；` 连接、去除重复句末标点后以 `。` 结束。
- 生命体征表（`VitalsCells/VitalsRows`）：保留模板中存在的体温(T)、脉搏(P)、呼吸(R)、血压(BP)、血氧(SpO₂)、身高、体重、BMI、头围等项，未填 `—`，每行 4 格（标签 + 数值两行，细边框），末行补空单元格。
- 初步诊断与签名块起始 x≈300 pt（右栏宽≈239 pt），标题与内容在块内左对齐并按栏宽换行/多条诊断换行，不逐行右对齐；签名两行不拆页。

### 0.3.2 引导式问诊独立页面与实时草稿

- **独立页面**：Android 新增 `Screen.CONSULT` 与 `ui/ConsultScreen.kt`（`AppRoot` 隐藏底栏、`BackHandler` 返回 `closeConsult()`），病历编辑页「AI 智能问诊」按钮改为 `AppViewModel.openConsult()`；`AppState` 增加 `consultDraft`，`AppViewModel` 增加 `openConsult/closeConsult/consultUpdateDraft`，草稿更新 450ms 防抖保存到 `record.values["_consult.draft"]`，`_consult.log` 与 `_consult.draft` 均以 `_` 开头不参与导出/AI 字段/进度。Windows 新增 `Pages/ConsultPage.xaml(.cs)`，`MainWindow.OpenConsult()` / `BackToEditor()` 在编辑页与问诊页间切换（保留 `Store.Current`），左右分栏：左侧当前单一问题与选项，右侧常驻可编辑草稿 `TextBox`（TextChanged 同步 store，仅 `RefreshQuestion()` 重建左侧避免草稿输入框重建/光标跳动）。
- **一问一答与现病史范围**：两端 `AiPrompts.consultMessages/ConsultMessages` 重写 system 提示（一次只问一个现病史单一问题、禁止既往史/个人史/婚育史/家族史/查体/辅助检查/诊断/计划、禁止重复、每轮输出更新后的 `draft`），user 消息新增【当前现病史草稿】【已问过的问题】与非现病史范围提示，并支持 `retryHint`。新增纯逻辑 `ConsultRules`（Android `core/AiPrompts.kt`、Windows `Core/AiPrompts.cs`，CoreCheck 覆盖）：疑问词/多问号检测 `isCompoundQuestion`、问题签名重复检测 `isDuplicateQuestion`、`needsRetry`；两端请求函数解析新步骤后若命中重复或多问，自动带【额外要求】重试一次。
- **草稿同步策略**：请求前记录 `draftAtRequest`；响应后若 AI 返回非空 `draft` 且当前草稿仍等于 `draftAtRequest`（用户未在请求期间手动修改）则替换并保存；否则保留用户手动修改，不覆盖输入。应用草稿（`consultApplyDraft` / `ApplyDraftAsync`）写入 `hpi.story` 并同步 `_consult.draft`，已有不同内容时二次确认；Android 应用后 `closeConsult()` 返回编辑页，Windows `BackToEditor()` 重建编辑页读取更新后的病历。

### 0.3.3 引导式问诊防重复循环

- **问题维度识别与相似度**：`ConsultRules.QuestionTopic/QuestionTopic` 将问题归入 `onset/site/nature/severity/duration/frequency/radiation/modify/treatment/general/associated` 等现病史维度；`IsDuplicateQuestion` 增加“同维度即视为重复”与字符二元组 Dice 系数 ≥ 0.6 判定，避免模型换说法重复同一问题。
- **提示词兜底**：system 提示新增“问诊记录已有 5 个及以上问题或下一候选与已问重复时，必须直接 `finished=true`，把待核实内容写入 `summary`”及重试附加要求；`MAX_QUESTIONS=8`。
- **重试后仍异常的处理**（Android `AppViewModel.requestConsultNext` / Windows `ConsultPage.RequestNextAsync`）：
  1. 首次解析后若 `needsRetry` → 自动带【额外要求】重试一次；
  2. 重试后若仍重复/多问：
     - 已问 ≥ 4 题或无可用的未覆盖维度 → 生成本地 `finished=true` 小结（`ConsultRules.autoFinishedSummary`），保留当前草稿，不再提问；
     - 已问 < 4 题 → 由 `ConsultRules.NextFallbackQuestion` 从内置 9 个现病史维度问题（诱因/部位/性质/程度/持续时间/加重缓解/伴随/本次诊治经过/一般情况）中选择一个尚未覆盖的题目与选项，保证流程继续推进；
  3. 若问诊记录已达 `MaxQuestions=8` 且模型仍未结束 → 同样自动结束并保留草稿。
- 所有分支都保留当前/AI 返回的最新 `draft`，结束后草稿仍可编辑并写入 `hpi.story`。

### 0.3.4 / 0.3.5 版式微调、分享预览与手机条款闪退修复

- **Android 设置内查看使用条款闪退修复**：`SettingsDetailScaffold` 已将详情内容包裹在 `verticalScroll` 中，而 `TermsDetail` 复用的 `TermsBody` 内部也带 `verticalScroll`，嵌套同方向滚动在测量时收到无限高度约束导致崩溃。`TermsBody` 新增 `scrollable: Boolean = true` 参数，`TermsDetail` 改为 `TermsBody(state.termsDoc, scrollable = false)`（由外层详情容器统一滚动），首次启动门禁仍使用默认可滚动版本。
- **基本信息无框两栏**：`RenderInfoGrid` 移除中间竖线与底部横线，仍按左 46% / 右 54% 两栏对齐。
- **生命体征无框分栏**：`RenderVitals` 不再添加 `RectOp`/`AddRect` 单元格边框，4 栏标签 + 数值直接按列对齐。
- **初步诊断双份布局**：`diag.primary` 上方输出 `DocInline`「初步诊断：」（与诊断依据同列左对齐）；在诊疗计划/自定义模块之后、签名空行之前再输出 `DocRight`「初步诊断：」，与 `DocSign` 同样起始于 `RightX≈300 pt`，左边缘与医师签名平齐。
- **分享前预览**：
  - Android：`MedicalDocumentRenderer.renderPreviewPng(doc, 144f)` 生成轻量预览图，新 `ui/RecordPreviewDialog.kt` 在 `Dialog` 内滚动显示（`BitmapFactory` 解码 + `Image`），并可通过新增 `FileIo.shareImage` 将通过 `renderPng` 生成的 300 DPI PNG 写入 `filesDir/share`，经 FileProvider 调起系统分享；预览内可进入原有导出/保存/复制 sheet。病历页右上角分享图标改为打开预览。
  - Windows：新增 `Pages/EditorPage.Preview.cs`（`ShowPreviewDialogAsync`），`MedicalDocumentRenderer.RenderPng` 生成 300 DPI PNG 后通过 `InMemoryRandomAccessStream` + `BitmapImage` 在 `ContentDialog` 内滚动预览，可直接保存 300 DPI PNG、保存 PDF，或点击「更多导出 / 复制 / JSON」进入原导出对话框；病历页顶部按钮改为「分享 / 导出」并打开预览。


### 0.3.6 运行日志与脱敏

- **统一日志核心**：Android `core/AppLog.kt` + `core/LogRedactor.kt`，Windows `Core/AppLog.cs` + `Core/LogRedactor.cs`；行格式 `yyyy-MM-dd HH:mm:ss.SSS 时区 [级别] [线程] [标签] 内容`，用户操作统一写入 `[UserAction] action=...`。
- **设备信息**：Android 采集厂商/型号/ABI/Android 版本/安全补丁/语言时区/屏幕密度/CPU/内存/存储/电池/应用版本与包名；Windows 采集 OS 与架构/运行时/CPU/区域时区/屏幕/工作集内存/应用版本。不采集 IMEI、序列号、Android ID、MAC 等硬件标识。
- **落盘与轮转**：Android `filesDir/logs/easycase-YYYYMMDD.log`，Windows `%LOCALAPPDATA%\EasyCase\logs\easycase-YYYYMMDD.log`；单文件超过 2 MB 切分，最多保留 7 个文件；所有文件写入异常被吞掉，日志失败不影响主流程。
- **崩溃捕获**：Android `Thread.setDefaultUncaughtExceptionHandler`；Windows `UnhandledException`、`AppDomain.CurrentDomain.UnhandledException`、`TaskScheduler.UnobservedTaskException`；写入 `[ERROR] [Crash]` 后继续原有处理。
- **脱敏策略**：写盘前统一 `LogRedactor.sanitize`：键值/JSON/中文键敏感字段替换为 `***`；Bearer/Basic/AWS4/JWT/`sk-`/`AKIA`/GitHub Token；URL userinfo 与敏感查询参数（含 `X-Amz-*`）；18 位身份证、11 位手机号、邮箱局部；长文本截断（普通 2000 / 错误 6000）。日志调用只传长度、数量、模式、耗时、错误文本与短 ID（前后各 4 位），不传 API Key、同步凭证、病历正文、AI/OCR/语音内容。
- **查看页面**：Android `SettingsScreen.kt` 的 `LogsDetail` 使用外层 `SettingsDetailScaffold` 唯一滚动（不嵌套 `verticalScroll`），支持刷新/复制/分享/导出到下载/清空；Windows `SettingsPage.xaml.cs` 的 `BuildLogsDetail` 使用等宽只读 TextBox 展示最近日志，支持刷新/复制/导出/打开日志文件夹/清空。日志页面自身操作也会记录 `log_*` 用户操作。
- **覆盖节点**：`MainActivity`/`App` 生命周期、`AppViewModel`/`AppStore` 病历与设置操作、编辑器导出/预览/OCR/语音、`ConsultPage`/`ConsultScreen` 智能问诊、`UpdateDialog`/`AppViewModel` 更新、同步与扫码、`FileIo` 文件读写均输出关键日志。测试：`windows/tools/CoreCheck` 与 Android `CoreTest` 均包含 `logRedactorMasksSensitiveValues`。


### 0.3.7 全面体格检查与可定制查体模板

- **生命体征行内加粗格式**：`DocVitals` 单元格在 4 栏无框布局中由「标签 + 数值上下两行」改为行内「加粗标签：数值」（`体温（T）：36.5℃`、`脉搏（P）：82次/分`、`呼吸（R）：18次/分`、`血压（BP）：128/78mmHg`、`血氧饱和度（SpO₂）：98%`、`身高：165cm`、`体重：60kg`、`BMI：22.0kg/m²`）。Android `MedicalDocument.kt` 新增 `CELL_INLINE_LABEL/CELL_INLINE_VALUE` 样式（9.2 pt 加粗/常规），`VITALS_ROW_H=23f`；Windows `MedicalDocumentRenderer.cs` 对应 `CellInlineLabelFont/CellInlineValueFont`（9.2 pt）与 `VitalsRowH=23f`。单元格标签直接取模板字段 `label`（内置字段标签均为全角括号），未填写仍显示 `—`。`MedicalDocumentBuilder.vitalsCells` 同时用 `vitals.spo2` 字段标签「血氧饱和度（SpO₂）」。
- **全面查体字段**：`tools/catalog_common.py` 的 `PE_FIELDS` 扩充为 14 项（`pe.general / pe.skin / pe.nodes / pe.head / pe.neck / pe.chest / pe.lungs / pe.heart / pe.abdomen / pe.abdomen.organs / pe.anus / pe.genital / pe.spine / pe.neuro`），每项提供完整正常描述与快捷异常短语；`pe.head` 覆盖头颅、眼、耳、鼻、口腔，`pe.chest` 为胸廓，`pe.abdomen` 为腹部外形/触叩听，`pe.abdomen.organs` 为肝、胆囊、脾、双肾、膀胱等腹部器官，`pe.anus` 为肛门、直肠（选填，默认「未查。」），`pe.genital` 为外生殖器（选填，默认「未查。」）。各模板 `pe_section(omit/ include=...)` 同步调整，保留专科检查分工。重建 `shared/catalog/catalog.json` 与两端 assets。
- **可定制体格检查模板**：`CustomModules.kt/.cs` 新增 `PE_OVERRIDE_ID = "override.pe"`、`normalizeExamOverride`（保留原 `pe.*` 字段 ID，新字段生成 `pe.custom.fN`，保留 `normal/suggestions/required/type/unit/options`，`normalPreset=true`）并在 `merge` 中用其替换内置 `pe` 章节（标题/说明/字段顺序均以覆盖为准），自定义模块仍追加在后；`MedicalDocumentBuilder` 的居中「体格检查」标题改用 `peSection.title`（默认「体格检查」）。存储复用 Android `catalog.customModules` / Windows `custom-modules.json` 中 `override.pe` 伪模块，不新增文件/同步字段；Android `AppViewModel` 新增 `peTemplateFor/savePeTemplate/resetPeTemplate`，Windows `AppStore` 新增 `PeTemplateFor/SavePeTemplate/ResetPeTemplate`，`customModulesFor` 仅返回 `custom.*` 以免与管理界面混淆。UI：Android `ExamTemplateDialog.kt`（字段增删/上下移/类型/必填/正常描述/快捷短语/提示/占位/单位/恢复默认），入口在 `TemplatesScreen` 卡片；Windows `TemplatesPage.Exam.cs`（`OpenExamManager/BuildExamManager`）与 `TemplatesPage.xaml.cs` 入口/元信息标签。修改立即进入有效 catalog，覆盖填写页、进度、本地质控、AI 上下文与导出。
- **测试**：CoreCheck 新增 `comprehensivePhysicalExamAndUserOverride`（21 项全通过）；Android `CoreTest` 同名测试（19 项全通过）；`docs/samples/` 与 `docs/screenshots/standard-record-preview.png` 已按新格式刷新。


### 0.3.8 Android 底部遮挡/滚动抖动修复、AI 使用统计与同步删除墓碑

- **Android 底部黑色遮挡条**：`AppRoot.kt` 的 `EasyCaseRoot` 外层新增全屏 `Box.background(MaterialTheme.colorScheme.background)` 覆盖 Scaffold 与弹窗；`SystemBarsEffect(dark, background)` 使用主题 `background.toArgb()` 同时设置 `window.decorView` 背景与 `window.navigationBarColor`（状态栏透明、对比度遮罩关闭），使隐藏底部导航栏的 `EditorScreen`/`ConsultScreen` 在透明系统栏区域也显示主题背景，不再露出黑色窗口底色。
- **Android AI 助手底部抖动**：`AiSheet.kt` 不再使用 `ModalBottomSheet`（其嵌套滚动连接在内部 `LazyColumn` 滑到底部时与惯性滚动/回弹争抢），改为 `Dialog(usePlatformDefaultWidth=false, decorFitsSystemWindows=false)` + 底部对齐 `Surface(shape=顶部圆角, fillMaxHeight(0.92f))`；`AiSheetContent` 添加 `statusBarsPadding/navigationBarsPadding/imePadding`，保留关闭按钮与返回键关闭。
- **AI 使用统计**：Android `core/AiUsage.kt`、Windows `Core/AiUsage.cs`（CoreCheck/Android CoreTest 同步测试）定义 `AiUsageDoc`（累计总量、成功/失败、输入/输出字符、总耗时、建议生成/应用数、`modeUsage`、`templateUsage`、`dailyCounts`）与 `AiUsage.record/recordApplied/summarize`；不保存任何内容/Key。Android `AppViewModel.recordAiUsage/recordAiApplied` 记录 `runAi`、`sendChat`、`testConnection`、`recognizeOnline`、`transcribeVoice`、智能问诊每次模型调用与建议应用；持久化 `LocalStore` `ai.usage`。Windows `AppStore.RecordAiUsage/RecordAiApplied` + `ai-usage.json`，在 `EditorPage.Ai.cs`、`ConsultPage.xaml.cs`、`SettingsPage.xaml.cs`、`EditorPage.Ocr.cs`、`EditorPage.Voice.cs` 接入。UI：Android `AiUsageStatsCard.kt`（Canvas 柱状/折线/圆饼图 + 指标卡 + 模板进度条）嵌入 `AiSettingsDetail`；Windows `SettingsPage.AiStats.cs`（Border 柱状、Viewbox Canvas Polyline 折线、PathGeometry ArcSegment 圆饼、ProgressBar 模板统计）通过 `BuildAiSection` 嵌入 AI 设置详情。
- **同步删除墓碑**：Models 新增 `DeletedRecord(id,deletedAt)` 与 `DeletedEnvelope(kind="easycase.deleted",schemaVersion,updatedAt,deleted)`；`SyncLogic.mergeRecordsWithDeletions` 合并本地/云端墓碑（同 id 取最新 deletedAt），墓碑 `deletedAt >= record.updatedAt` 时移除本地/云端记录并保持墓碑，记录 `updatedAt > deletedAt` 时保留记录并清除墓碑；返回 `mergedDeleted/deletedApplied/remoteDeletedRemoved/tombstonesChanged`。`SyncService.sync/SyncAsync` 在 `syncRecords=true` 时读写远端 `deleted.json`，先上传合并后的 `records.json`（支持空数组）与 `deleted.json` 再本地应用；`parseRecords` 允许空 backups，新增 `parseDeleted` 校验 kind。本地持久化：Android `LocalStore` `sync.deletedRecords` + `AppViewModel.deletedRecords`；Windows `AppStore.DeletedRecords` + `deleted-records.json`，删除记录时写入墓碑并在自动/手动同步后以 `MergedDeleted` 替换本地墓碑。同步结果消息增加「删除状态：清理本地 X、清理云端 Y」。


### 0.3.9 Windows 更新修复、综合 AI 智能问诊、任意章节模板定制与在线病历管理

- **Windows 检查更新修复**：`UpdateDialog.CheckAsync` 移除静态 `_checking` 阻塞门；启动静默检查与手动检查相互独立，手动点击时取消正在进行的静默检查并显示「检查更新」进度弹窗（可取消），完成后显示「已是最新版本」、更新下载窗口或可读失败原因；手动点击始终先写 `[UserAction] action=update_check manual=true` 日志，取消写 `update_check_cancel silent=…`。修复旧 CancellationTokenSource 已释放导致 `ObjectDisposedException` 的问题。`UpdateService.CheckAsync` 主源超时缩短为 10 秒，失败时自动回退 GitHub Releases API（`/releases/latest` 或 beta `/releases?per_page=10`，解析 tag/name 中的版本与 build、`easycase-<ver>-windows-x64.zip` 资产、`size` 与 `digest: sha256:` 校验值），两者均失败返回包含主源/备用源原因的提示。
- **综合 AI 智能问诊**：两端 `AiPrompts.consultMessages/ConsultMessages` 改为多章节提示词，动态列出 `ConsultTargets.targets(template, record)` 选出的采集范围（`hpi`、`*_focus` 专科问诊、`past`、`personal`、`repro`、`family` 及儿科病史章节，按性别过滤 `appliesTo=female`，排除主诉/生命体征/查体/辅助检查/诊断/计划），每轮一问、按章节顺序推进、最多 24 问（`ConsultRules.MAX_QUESTIONS=24`），要求每轮输出 `drafts` 对象（键为字段 ID）。`parseConsult` 读取 `drafts` 并保留旧 `draft` 兼容；`ConsultTargets` 提供 `normalizeValue`（单选/多选选项归一化）、`buildApplyUpdates`（仅保留有效目标字段）、`mergeDrafts`（请求期间手动修改的字段不被 AI 覆盖）与 `nextFieldFallback`（模型重复且静态兜底用尽时按未覆盖字段生成确定问题）。`ConsultRules.questionTopic` 增加过敏/预防接种/传染病/手术/家族/月经/婚育/吸烟/饮酒/职业/长期用药/既往疾病等维度，`nextFallbackQuestion` 增加 13 个既往史/个人史/婚育史/家族史兜底问题。持久化新增 `_consult.drafts`（`ConsultDrafts` JSON），读取时兼容迁移旧 `_consult.draft`，并继续同步写入 `_consult.draft`（现病史）以兼容旧版。Android `AppState.consultDrafts` / `consultUpdateDraft(fieldId,text)` / `consultApplyDrafts`，`ConsultScreen` 按章节分组渲染可编辑字段草稿；Windows `ConsultPage` 新增 `_drafts` 与动态 `_draftHost`（按章节分组字段输入框），`ApplyDraftsAsync` 列出冲突字段确认后一次性写入所有非空字段并清理本地墓碑；两端 `EditorScreen`/`EditorPage` 将「AI 智能问诊」入口卡片/按钮移至主诉与现病史之间，并移除现病史内旧入口与 Android 已废弃的 `HpiConsultPanel`。
- **引导式采集默认关闭**：Android `EditorScreen` `guideOpen` 改为 `rememberSaveable(record.id) { mutableStateOf(false) }`；Windows `EditorPage.BuildPage` `_guideOpen = false`，仅在点击「引导式采集」后展开。
- **任意章节模板定制**：`CustomModules` 将 `override.pe` 机制泛化为 `override.<sectionId>`：`overrideId/overrideTargetId`、`normalizeOverride(sectionId, section, original)`（保留原字段 ID 与 `appliesTo/warnLow/warnHigh/formula` 等元数据，新字段生成 `<sectionId>.custom.fN`，支持 `text/textarea/number/decimal/date/select/multi/computed`，select/multi 无选项降级）、`merge` 用覆盖替换同 ID 内置章节（兼容旧 `override.pe`；`normalPreset` 沿用内置章节），旧 `normalizeExamOverride/normalizeExamOverride` 作为 `pe` 包装保留；`CustomModules` 生成字段仍追加在末尾。存储 API 泛化为 Android `sectionTemplateFor/saveSectionTemplate/resetSectionTemplate`、Windows `SectionTemplateFor/SaveSectionTemplate/ResetSectionTemplate`（`peTemplateFor/...` 为兼容包装），`saveCustomModule/deleteCustomModule` 保留全部 `override.*`。UI：Android `ExamTemplateDialog` 重写为带章节选择 chips 的「章节模板」编辑器（支持单选/多选选项、日期、自动计算类型，一键默认/快捷短语/提示/占位/单位、按章节恢复默认）；Windows `TemplatesPage.Exam.cs` 同理（章节选择、Options 编辑、保存当前章节/恢复当前章节默认），模板卡片元信息显示「已定制 N 个章节」。
- **在线病历管理**：新增纯逻辑 Android `core/OnlineRecords.kt` / Windows `Core/OnlineRecords.cs`（`OnlineRecordsLogic`，两端测试覆盖）：`compare(local, remote, localDeleted, remoteDeleted)` 先按云端墓碑过滤已删除旧副本，再按最近修改时间输出 `local_only` / `cloud_only` / `same` / `different` 条目与各桶计数；`uploadRecord` 用本机记录替换云端副本并清除对应云端墓碑；`pullRecord` 用云端记录替换本机副本并清除本地墓碑；`deleteRecord` 同时移除两端记录并写入相同 `deletedAt` 的本地/云端墓碑。`SyncService` 新增 `loadOnline/uploadOnlineRecord/pullOnlineRecord/deleteOnlineRecord` 及 Windows 异步版本（删除先写 `deleted.json` 再写 `records.json`，上传/拉取正确清理对应墓碑）。Android `AppState` 新增 `onlineBusy/onlineLoaded/onlineDiff/onlineMessage/onlineError` 与 `refreshOnline/uploadOnlineRecord/pullOnlineRecord/deleteOnlineRecord`，`OnlineRecordsCard.kt` 嵌入 `SyncDetail`：Canvas 环形图 + 图例/数量/占比，列出每份病历状态与最近修改时间（不一致同时显示本地与云端时间），提供上传/拉取/删除及覆盖/删除确认；Windows `SettingsPage.Online.cs` 同理（Canvas 饼图 + 图例、最近修改时间、确认与 Toast，自动随同步页加载/刷新），嵌入 `BuildSyncDetail`。


### 0.4.0 AI 用量同步、使用设备情况与关于页项目/作者信息

- **AI 用量设备化与汇总**：Android `core/AiUsage.kt` / Windows `Core/AiUsage.cs` 新增 `AiUsageDevice`（id/name/platform/updatedAt + 总量/成功失败/字符/耗时/建议/模式/模板/每日计数）、`AiUsageSyncEnvelope`（`kind="easycase.ai-usage"`、`schemaVersion=1`、`updatedAt`、`devices[]`）；`AiUsageDoc` 增加 `deviceId/deviceName/platform/devices` 本机身份与设备快照。`AiUsage.ensureDevice` 初始化/迁移本机快照；`record/recordApplied` 在更新本机总计的同时刷新 `devices[本机]` 快照；`mergeForSync(doc, remoteDevices, nowIso)` 合并规则：本机 id 条目始终以本机统计为准，其他设备条目保留 `updatedAt` 较新者，输出按 id 排序；`summarize` 汇总全部设备（本机快照 + 对等设备快照）的总量、模式、模板、每日趋势并生成按调用量排序的 `devices: List<AiDeviceSummary>`（含本机标识、平台标签、最近使用日期 `dailyCounts` 最大日期、同步时间 `updatedAt`），旧本地统计无设备映射时自动视作单台本机设备。
- **设备身份**：Android `LocalStore.loadOrCreateAiDeviceId()`（`ai.deviceId` UUID）+ `Build.MANUFACTURER Build.MODEL` 名称 + `android` 平台，`AppViewModel` 初始化时 `ensureDevice` 并保存；Windows `AppStore` 使用 `ai-device.id` 文件 + `Environment.MachineName` + `windows` 平台，`LoadAiUsage`/`ReplaceAiUsage` 确保设备身份。
- **同步接入**：`SyncConfig` 新增 `syncAiUsage: Boolean = true`（旧配置缺省视为开启）；`SyncService.sync/SyncAsync` 新增可选参数 `localAiUsage` 与 `SyncRunResult.mergedAiUsage`；开启时读写远端 `ai-usage.json`（`SyncLogic.AI_USAGE_FILE`，`ParseAiUsage/parseAiUsage` 校验 kind），按 `AiUsage.mergeForSync` 合并并仅在设备映射变化或文件缺失时上传，消息追加「AI 用量：汇总 N 台设备（已写入云端/云端已是最新）」；至少勾选病历/设置/AI 用量之一即可同步。Android `AppViewModel.syncNow`、Windows `SettingsPage.SyncNowAsync`/`App.AutoSyncOnStartupAsync` 传入本机 `AiUsageDoc` 并在成功后应用 `mergedAiUsage`（Android `aiUsage` state + `store.saveAiUsage`；Windows `Store.ReplaceAiUsage`）；自动同步条件、启动日志、同步设置保存日志与 QR 同步码（`ru` 字段）均补充 `syncAiUsage`。同步与备份 UI 两端新增「同步 AI 使用统计」开关及说明。
- **使用设备情况 UI**：Android `AiUsageStatsCard.kt` 在模板统计后增加「使用设备情况（按调用次数，圆饼图）」：`DevicePieChart`（Canvas 圆饼 + 图例显示设备名/本机标记/次数/占比）与 `DeviceUsageCard` 列表（颜色点、设备名、本机/平台徽标、调用次数与占比、成功/失败、输入/输出字符、累计耗时、AI 建议生成/采纳、最近使用日期与最近同步时间）；无记录时也展示当前设备信息与开启同步提示。Windows `SettingsPage.AiStats.cs` 同理新增 `BuildDevicePieChart`（复用 `BuildPieSlice`）与 `BuildDeviceUsageCard`，统计副标题/说明更新为可跨设备汇总。
- **关于页项目与作者信息**：Android `SettingsScreen.AboutDetail` 使用 `LocalUriHandler`，Windows `SettingsPage.BuildAboutCard` 使用 `Process.Start(UseShellExecute=true)`；显示项目名称/仓库（`github.com/TheTianQiong/EasyCaseForMedicalStudent`）、发布页（`release.878624.xyz/easycase`）、问题反馈（Issues）及作者 TheTianQiong（天穹）GitHub 主页（`github.com/TheTianQiong`），提供「GitHub 仓库」「发布页」「问题反馈」「作者 GitHub 主页」按钮用系统浏览器打开，链接文本可选中复制（Windows）。


### 0.4.1 病历页右侧滑动导航、层级折叠与长文本窗口编辑

- **Android `ui/EditorScreen.kt`**：
  - 新增 `EditorSectionRail`（右侧一级滑动条）：`awaitEachGesture` 单手势处理点按/上下滑动/按住向左滑（dx>18dp）或长按 450ms；条目为「患者 + 模板全部章节」，按实际高度等分并高亮 `derivedStateOf(listState.firstVisibleItemIndex)` 对应的大项；向下 `onScrub` 使用 `scrollToItem`，点击使用 `animateScrollToItem`。`RailSubPanel` 在滑动条左侧显示当前章节字段（过滤自动计算与当前不适用项）及已填摘要/勾选标记，点击调用 `jumpToRailField` 展开章节与字段后通过 `BringIntoViewRequester` 定位。
  - 折叠状态：`sectionCollapsed` / `fieldCollapsed`（`mutableStateMapOf`，按 record.id 记忆）与 `CollapsibleField` 包装；`QuickActions` 新增「收起全部/展开全部」；`SectionCard` 标题行点击折叠；字段折叠后显示 `ValuePreview` 单行摘要；`SuggestionRow` 改为默认收起的「常用预填项（N）· 展开」并保留一行预览；`LongTextEditorDialog` 为 textarea 与长文本提供大输入框弹窗（保存写回 `vm.updateValue`）；布局的 `LazyColumn` 置于 `Box` 中并在右侧预留 78dp。
- **Windows `Pages/EditorPage.xaml.cs`**：
  - 布局在表单区右侧叠加 `_railHost`（56 宽一级滑动条）与 `_railSubHost`（224 宽二级小项面板）；`CurrentRailNodes`/`RefreshRail`/`LayoutRailNodes`/`UpdateRailActive`/`HighlightRail` 维护节点与当前章节高亮（重建后通过 `DispatcherQueueTimer` 延迟到布局完成再计算，避免瞬态 Y=0 误判）；`RailHost_PointerPressed/Moved/Released/CaptureLost` 处理点击、垂直拖动 `StartBringIntoView(AnimationDesired=false)`、向左拖动 >18 或 450ms 长按 `OpenRailSub`；`RefreshRailSub` 构建小项列表，点击 `JumpRailField` 展开章节/字段并 `ScrollToElement`。
  - 折叠状态：`_collapsedSections` / `_collapsedFields` / `_prefillOpen` HashSet（按病历 ID 重置）；`BuildSectionCard` 标题改为透明按钮切换折叠；`BuildFieldControl` 增加折叠按钮、折叠摘要与「窗口编辑」按钮；长文本/textarea 通过 `ShowFieldPopupAsync` 弹出 `ContentDialog` 大输入框（含字数统计与语音输入），保存 `ApplyExternalValue` 并重建表单；`RefreshQuickActions` 新增「收起全部/展开全部」；左侧目录跳转复用 `JumpRailSection` 以展开已折叠章节。


### 0.4.2 导航与预填展示调整

- **字段标题**：Android `CollapsibleField` 与 Windows `BuildFieldControl` 移除字段标题后的「预填 N」文本，仅保留字段名、必填 `*` 与折叠/窗口编辑按钮；`SuggestionRow` / `_prefillOpen` 折叠逻辑不变。
- **Android 滑动条自动显隐**：`EditorScreen` 新增 `railVisible` / `railInteracting`，`LaunchedEffect(listState.isScrollInProgress, railInteracting, railSubSectionId, railVisible)` 在滚动或按住滑动条时显示，停止后延迟 1500ms（小项面板打开时 3500ms）隐藏并关闭小项；`EditorSectionRail` 新增 `onInteractingChange` 回调（`awaitEachGesture` 内 `try/finally`）；`LazyColumn` 右侧 padding 恢复 16dp，滑动条仅在显示时以半透明浮层叠加，不再预留空间。
- **Windows 移除右侧导航并增强左侧目录**：删除 `_railHost` / `_railSubHost` / `_railToggleButton` 及全部 Rail 节点、手势、二级面板方法，顶部栏恢复 5 列；`RefreshToc` 改为章节行 + 箭头展开按钮（`_tocExpandedSections`），展开后缩进列出可填写字段（`BuildTocFieldItem`，已填显示 ✓），点击调用 `JumpToTocField` 展开章节/字段并 `ScrollToElement`；`JumpToSection`、`UpdateTocActive`（基于表单卡片位置 + 120ms 延迟，防止重建瞬态误判）、`ApplyTocHighlight` 与 `_tocActions` 实现当前章节高亮；`_tocScroll` 在 TOC 重建后恢复滚动位置，`RefreshToc` 不再调用右侧导航刷新。


### 0.4.3 Android 「索」字导航、透明度设置与动画反馈

- **Android 导航入口重构**（`ui/EditorScreen.kt`）：新增 `CollapsedRailTab`（30dp 宽圆角竖条，仅显示「索」字，`graphicsLayer` alpha 使用 `state.navRailOpacity` 并经 `animateFloatAsState(tween(300))` 过渡，`pressScale` 缩放反馈）；`railExpanded` 控制 `AnimatedVisibility(expandHorizontally/shrinkHorizontally + fadeIn/fadeOut)` 展开 `ExpandedSectionRail`（108dp 宽，含「病历导航 ×」头部与完整章节名列表）；节点 `pointerInput` 按下跳转、松开未触发小项时收起，按住向左滑 >18dp 或长按 450ms 打开 `RailSubPanel`（`AnimatedVisibility` 滑入/滑出 + 淡入淡出）；点击小项 `jumpToRailField` 后收起导航与小项。切换 `uiTab` 自动收起（`LaunchedEffect(uiTab)`）。
- **Android 导航透明度设置**：`LocalStore.loadNavRailOpacity/saveNavRailOpacity` 读写 SharedPreferences `nav.railOpacity`（默认 0.55，范围 0.15..1.0）；`AppState.navRailOpacity` 与 `AppViewModel.setNavRailOpacity` 更新状态并记录 `nav_rail_opacity` 操作日志；`ui/SettingsScreen.kt` `AppearanceDetail` 新增「病历导航栏透明度」卡片（Material3 `Slider` 15%–100%，`onValueChangeFinished` 时保存，实时百分比）。
- **Android 动画与按压反馈**：`ui/AppRoot.kt` 使用 `AnimatedContent`（按 `Screen.ordinal` 方向滑动 + 淡入淡出，`tween`）切换页面，底部 `NavigationBar` 用 `AnimatedVisibility(slideInVertically/slideOutVertically + fade)` 随编辑页显隐；`EditorScreen` 为章节内容、字段主体、常用预填项与收起提示加 `AnimatedVisibility(expandVertically/shrinkVertically/fade)`；`ui/Components.kt` 新增 `Modifier.pressScale()`（`pointerInput` 在 Initial 阶段监听按压，`animateFloatAsState(spring)` 缩放 0.94/1.0，不消费事件）并应用于 `ActionChip`、`SelectChip`、章节标题、字段折叠按钮、导航节点与小项、`ThemeSwatch`、底部 `NavigationBarItem`。
- **Windows 过渡**（`MainWindow.xaml.cs`、`Pages/EditorPage.xaml.cs`）：`ContentFrame.Navigate` 使用 `EntranceNavigationTransitionInfo`；左侧 `_tocPanel` 使用 `EntranceThemeTransition + RepositionThemeTransition`，`_formPanel` 使用 `RepositionThemeTransition` 使目录展开与章节/字段折叠平滑过渡。


### 0.4.4 Android 导航样式、纯黑模式与毛玻璃/液态玻璃

- **外观选项与 OLED 检测**（新增 `core/AppearanceSupport.kt`）：`NavLabels.shortLabel(sectionId, title)` 将 `patient/chief/hpi/*_focus/past/personal/repro/family/vitals/pe/em_*/*_exam/aux/diagnosis/plan/peds_*` 映射为单个汉字（信/主/现/专/既/个/婚/家/生/体/急/专/辅/诊/治/出/喂/长，自定义章节回退标题首字）；`OledSupport.detectOled()` 读取 `/sys/class/graphics/fb0` 与 device-tree 面板信息（amoled/oled/poled 判定为 OLED，lcd/ips/tft/ltps 判定为 LCD），读不到时按 Google Pixel 与 Samsung 旗舰机型保守启发式判断，结果仅为尽力检测；`AppearanceOptions` 规范化 `glassStyle=classic|frosted|liquid`、`navRailStyle=strip|floating`、`pureBlackMode=auto|on|off` 并提供 `effectivePureBlack(mode, oledDetected)`。
- **持久化与状态**（`core/LocalStore.kt`、`ui/AppViewModel.kt`）：SharedPreferences 新增 `nav.style`（默认 `strip`）、`nav.floatX`/`nav.floatY`（悬浮图标归一化位置，默认 `1.0/0.5` 右侧居中）、`appearance.pureBlack`（默认 `auto`）、`appearance.glass`（默认 `classic`）；`AppState` 增加 `navRailStyle/navFloatingX/navFloatingY/pureBlackMode/oledDetected/glassStyle`，`AppViewModel` 新增 `setNavRailStyle/setNavFloatingPosition/setPureBlackMode/setGlassStyle` 并记录操作日志。
- **主题材质与纯黑**（`ui/Theme.kt`、`ui/AppRoot.kt`）：`EasyCaseTheme(themeMode, colorId, pureBlack, glassStyle)` 新增参数；`pureBlackScheme` 在深色主题下将 background/surface/surfaceContainer* 替换为 `#000000`–`#171717`；`glassScheme` 将 background/surface 设为透明、各级 surfaceContainer 设为半透明（毛玻璃透明度较高、液态玻璃更低），`GlassBackdrop` 绘制主题色渐变底、模糊光斑（液态玻璃额外缓慢流动并叠加可移动白色高光）；`LocalGlassStyle` 供组件读取材质；`AppRoot` 依据 `effectivePureBlack` 与 `glassStyle` 传入主题，玻璃模式下系统栏使用对应深/浅底色（纯黑时系统栏为纯黑），页面根节点透明以透出背景。
- **病历页导航双样式**（`ui/EditorScreen.kt`）：移除「索」字入口；`railEntries` 增加 `shortLabel`（`NavLabels.shortLabel`）。`strip` 样式渲染 `SingleCharRail`（右侧居中、34dp 宽竖排单字，激活项高亮，支持竖向滚动，按下立即跳转并显示完全不透明，按住向左滑 >18dp 或长按 450ms 打开二级小项面板）；`floating` 样式渲染 `FloatingRailIcon`（44dp 圆形图标按钮，`BoxWithConstraints` + 归一化坐标 `offset` 定位，自定义指针手势区分点击/拖动，拖动结束后 `setNavFloatingPosition` 持久化位置；点击后右侧展开 108dp `ExpandedSectionRail`）。两种样式均保留小项面板、章节/字段展开定位与展开/收起动画；`SingleCharRail`/`FloatingRailIcon`/`ExpandedSectionRail` 背景透明度按材质调整。
- **设置界面**（`ui/SettingsScreen.kt`）：外观详情新增「界面材质」（经典纯色/毛玻璃/液态玻璃）、「纯黑模式（OLED）」（显示检测结果与当前生效状态，自动/开启/关闭）、「病历导航栏样式」（单字导航条/悬浮图标（可拖动））卡片，并更新透明度说明为未选中/未展开状态生效。


### 0.4.5 测试版：检查附件、OCR 防错与多供应商、上下标、玻璃外观修复

- **文档读取与 OCR 修复**（新增 `core/DocumentSupport.kt`，更新 `core/OcrHelper.kt`、`core/AiTools.kt`）：`DocumentSupport.readBytes` 一次性读取 content/file URI 字节（≤50MB），`detectKind` 依魔数识别 PNG/JPG/PDF；图片先按 EXIF 方向旋转、白底合成并压缩为 ≤1600px JPEG；PDF 用 `PdfRenderer` 逐页渲染前 10 页（缩放上限 3x）。离线 OCR `OcrHelper.recognizeJpegPages` 逐页 ML Kit 识别；在线 OCR `OnlineOcrClient.recognize(settings, key, jpegPages)` 逐页请求并拼接页码，修复底部预览/相册 URI 二次读取失败导致的“无法读取图片”。`EditorScreen` 相册改用 `OpenDocument`（PNG/JPG/PDF），失败提示区分“在线/离线文字识别失败”。
- **DeepSeek-OCR 官方配置**（`AiTools.kt`、`SettingsScreen.kt`）：新增 `deepseek-ocr-siliconflow`（`https://api.siliconflow.cn/v1`）、`deepseek-ocr-modelscope`（`https://api-inference.modelscope.cn/v1`）、`deepseek-ocr`（官方 vLLM `http://127.0.0.1:8000/v1`），模型 `deepseek-ai/DeepSeek-OCR`；`ToolSettings.promptMode`（`auto|free|markdown`）持久化到 `ocr.promptMode`；DeepSeek-OCR 请求使用官方提示词 `"\n<|grounding|>Convert the document to markdown. "` 或 `"\nFree OCR. "`，image 在前、text 在后，`temperature=0`、`max_tokens=8192`；`cleanOcrText` 去掉 `<|det|>…<|/det|>`、`<|ref|>…` 等标记；本地 `127.0.0.1`/`localhost`/局域网 vLLM 允许空 Key。
- **实验室/影像学检查附件**（`data/Models.kt`、`core/LocalStore.kt`、`ui/AppViewModel.kt`、`ui/EditorScreen.kt`）：`CaseRecord.attachments: List<ExamAttachment>`（id/name/mime/kind=lab|imaging/size/createdAt/storedName/parsedText/parsedEngine），文件保存到 `files/easycase/attachments/<recordId>/<storedName>`（删除病历同步清理目录）；`ExamAttachmentsCard` 位于「辅助检查」章节：选择实验室/影像学分类 → OpenDocument 选 PNG/JPG/PDF → 保存存档；选择离线/在线 OCR → `recognizeAttachment` 解析并写回附件；弹窗可编辑识别文字，支持填入 `aux.results`（自动加分类/文件名标题）或打开 AI 助手按模板整理；解析失败区分在线/离线；私有文件不进入云同步。
- **多供应商配置**（`data/Models.kt`、`core/LocalStore.kt`、`ui/AppViewModel.kt`、`ui/SettingsScreen.kt`）：新增 `ProviderProfile`；LocalStore 按 `providers.<ai|ocr|voice>.profiles` JSON 保存列表、`providers.<category>.active` 记录当前、`providers.<category>.key.<id>` 使用独立 Android Keystore AES-GCM `easycase_provider_keys_v1` 保存每个配置的 Key；首次升级自动从旧单配置迁移为 `default` 配置。`AppState` 增加 `aiProfiles/ocrProfiles/voiceProfiles` 与 active ID；ViewModel 新增 `saveXSettings(..., profileName)`、`saveXProfileAsNew`、`activateXProfile`、`deleteXProfile`；`SettingsScreen` 的 AI/OCR/语音卡片显示已保存供应商 chips（点击切换）、配置名称、保存当前/另存为新供应商/删除当前供应商；QR/云同步应用后同步更新当前 profile。
- **OLED 检测修复**（`core/AppearanceSupport.kt`）：`OledSupport.detectOledFrom` 增加品牌/设备/硬件/主板参数与更多面板路径（fb0/fb1/name、leds、devicetree）；面板含 amoled/oled/poled 判 OLED、lcd/ips/tft/ltps 判 LCD；无法读取时对 Google/Samsung/OnePlus/OPPO/vivo/iQOO/Xiaomi/Redmi/Huawei/Honor/Nothing/Sony/Asus/Motorola/Lenovo/Meizu/ZTE/Nubia/Realme 等主流品牌及 Pixel/Galaxy/SM- 机型判定为 OLED（手动开启/关闭仍可用）。
- **毛玻璃/液态玻璃重做**（`ui/Theme.kt`）：`glassScheme` 进一步降低 surfaceContainer*/surfaceVariant 透明度（液态 0.13–0.36、毛玻璃 0.31–0.58），`outlineVariant` 改为白色玻璃边线；`GlassBackdrop` 改为 Compose `Canvas` 径向渐变：7 个高饱和主题色/青紫青粉橙光球（随 phase 移动），毛玻璃叠加柔和顶部白光；液态玻璃额外绘制 12000ms 流动光带、双高光描边圆环与扫光带，系统栏/页面背景透明透出背景。
- **正文上下标**（新增 `core/ScienceText.kt`，更新 `ui/AppViewModel.kt`、`ui/EditorScreen.kt`、Windows `Core/ScienceText.cs`/`Pages/EditorPage.xaml.cs`）：Unicode 上下标映射（0-9、+/-、=、括号、常用字母）；`normalizeScientific` 将 `^9`/`^{-9}`/`^{2}`、`_{2}`/`_2` 转为 `⁹`/`⁻⁹`/`²`/`₂`；Android `updateValue` 自动规范化，长文本窗口编辑器改为 `TextFieldValue` 并提供「上标选中/下标选中/×10⁹/×10⁻⁹/²/₂/转换 ^/_」工具栏；Windows 字段失焦、弹窗保存及应用外部值时规范化。


### 0.4.6-beta 测试版标识、供应商列表、iOS 材质与动画开关

- **测试版标识**：`version.properties` 的 `versionName=0.4.6-beta`；Android `AppVersion.name` 保留 `0.4.6-beta` 用于展示，新增 `numericName`（去掉 `-beta`）供更新接口使用，`UpdateClient.check` 默认发送 `numericName`；Windows `UpdateService.CurrentVersion="0.4.6"`（接口用）、`DisplayVersion => "0.4.6-beta(20261230002)"`；csproj `Version=0.4.6-beta`、`InformationalVersion=0.4.6-beta(20261230002)`；发布包与 GitHub tag 带 `-beta`。
- **供应商列表与弹窗编辑**（`ui/SettingsScreen.kt`、`ui/AppViewModel.kt`）：移除内联表单/chips，新增 `ProviderOption`、`ProviderListSection`、`ProviderRow`、`ProviderEditDialog`。列表先显示已配置供应商（`isConfigured` 依据有效 Key 或非默认自定义配置；当前使用置顶并标「当前」），再显示未配置的常见服务商（AI 增加「硅基流动」预设到 `shared/catalog/catalog.json` 并同步客户端 assets），末尾「＋ 新增配置」；点击已配置行或常见服务商弹出配置对话框，可修改配置名称、服务商预设、Base URL、模型、API Key（AI 还含 temperature，OCR 含 DeepSeek-OCR 官方提示词模式，语音 system 隐藏接口字段）、测试连接（AI）、删除配置；保存调用 `updateXProfile` 并 `activateXProfile`（新配置调用 `saveXProfileAsNew`）。ViewModel 新增 `getProviderKey(category, id)` 与 `updateAiProfile/updateOcrProfile/updateVoiceProfile`（按 id 更新列表与 Keystore Key；若为当前配置同时更新旧单配置字段与状态）。
- **iOS 风格毛玻璃 / 液态玻璃**（`ui/Theme.kt`）：`glassScheme` 改为 iOS 材质透明度梯度：毛玻璃深 0.64→0.44 / 浅 0.76→0.50，液态玻璃深 0.38→0.24 / 浅 0.48→0.30；`outlineVariant` 为白色细边线（深 0.18/0.36，浅 0.68/0.90）。`GlassBackdrop` 改为低饱和柔光：中性 iOS 系统底色（浅 `#F5F5F7→#E9E9EF`，深 `#101014→#1B1B20`）+ 蓝/紫/粉/主题色低透明度大光斑（0.10–0.30），毛玻璃为静态顶部柔光，液态玻璃为缓慢漂移（14s）+ 顶部高光渐变 + 轻微扫光；移除高饱和霓虹光球、圆环和粗光带。
- **动画效果开关**（`ui/Theme.kt`、`ui/AppRoot.kt`、`ui/Components.kt`、`ui/EditorScreen.kt`、`ui/SettingsScreen.kt`）：新增 `LocalAnimationsEnabled`（`EasyCaseTheme(animationsEnabled=...)` 提供）与 `AppState.animationsEnabled` / `LocalStore` `appearance.animations`（默认 true）/ `setAnimationsEnabled`；设置「外观 → 动画效果」提供开关。关闭时：`pressScale` 不生效；AppRoot 底部 `AnimatedVisibility` 使用 `EnterTransition.None/ExitTransition.None`，页面 `AnimatedContent` 使用 `None togetherWith None`；EditorScreen 导航图标/单字条/展开栏/小项面板/章节/字段/预填项动画均为 None，`animateFloatAsState` 使用 `snap()`，导航跳转改为非平滑滚动；`GlassBackdrop` 液态玻璃停止相位动画。


### 0.4.6 正式版：上层磨砂遮挡与单字导航自动显隐

- **上层窗口近不透明**（`ui/Theme.kt` 及 `AiSheet.kt`、`CustomModuleDialog.kt`、`ExamTemplateDialog.kt`、`RecordPreviewDialog.kt`、`UpdateSheet.kt`、`EditorScreen.kt`）：`glassScheme` 将 `surfaceContainerHigh` 固定为 0.96 不透明度（Material3 AlertDialog 默认容器），使配置供应商等弹窗基本遮挡下层页面；新增 `overlayPanelColor()`（经典模式取 `surfaceContainerLowest`，玻璃模式为 `#F4F4F8`/`#1C1C1E` 且 0.98 不透明度）用于全屏 Dialog 根 Surface、ModalBottomSheet 容器（AI 助手、章节模板、自定义模块、病历预览、导出/OCR/更新面板）；`ExpandedSectionRail` 背景 alpha 提升至液态 0.90 / 毛玻璃 0.94，`SingleCharRail` 0.84/0.90，`FloatingRailIcon` 0.88/0.92，`RailSubPanel` 改用 `overlayPanelColor()`；弹窗内提供配置列表与编辑表单更清晰。
- **单字导航条自动显隐与点击展开**（`ui/EditorScreen.kt`）：新增 `railVisible` 与 `stripRailStyle`；`LaunchedEffect(listState.isScrollInProgress)` 在滚动时设 `railVisible=true`；自动隐藏 `LaunchedEffect(railVisible, railExpanded, railInteracting, railSubSectionId, listState.isScrollInProgress, stripRailStyle)`：滚动/按住导航交互期间不隐藏，静止后按状态等待 3s（单字条）/3.5s（完整导航）/4s（小项面板），然后收起 `railExpanded=false`、关闭小项并 `railVisible=false`；切回病历 Tab/切换导航样式时 `railVisible=true`，进入其它 Tab 重置。`SingleCharRail` 参数由 `onJump` 改为 `onExpand`：点击（未拖动、未触发小项）回调 `onExpand` 将 `railExpanded=true` 展开 108dp `ExpandedSectionRail`（完整章节名称）；完整导航 `onSelect` 收起为单字条并保持可见等待自动隐藏，`onCollapse` 立即隐藏；小项面板仅完整导航展开时显示（`end=120dp`）。


### 0.4.6 液态玻璃折射层（参考 shuding/liquid-glass）

- `ui/Theme.kt` 新增 `LocalLiquidPhase: State<Float>` 与 `Modifier.liquidGlassLens(shape)`：仅在 `glassStyle == liquid` 时生效，`drawWithContent` 内以 RoundedRect 轮廓绘制顶部内阴影（模拟 `0 -10px 25px inset`）、9dp/4dp 内缘白光带（模拟 shuding/liquid-glass 的圆角 SDF 折射边缘）、随 phase 扫动的斜向反射带、底部暗折射边与 1.3dp 渐变外沿高光；phase 在 draw 阶段读取 `State<Float>`，仅触发重绘不触发重组；`EasyCaseTheme` 使用 11s 无限往返动画提供 phase，`animationsEnabled=false` 时固定 0.5。应用于 `SettingsCard`、`ProviderRow`、`HomeScreen` 记录/快速开始卡片、`EditorScreen` 患者/章节/清单/检查附件卡片以及 `ExpandedSectionRail`、`SingleCharRail`、`FloatingRailIcon`。


### 0.4.7-beta 毛玻璃/液态玻璃底部导航与实时折射

- **GlassBottomBar（新增 `ui/GlassBottomBar.kt`，接入 `ui/AppRoot.kt`）**：非经典材质下替换 Material3 `NavigationBar`。毛玻璃为全宽顶部圆角浮层（`RoundedCornerShape(topStart=24dp, topEnd=24dp)`，高度 70dp），渐变半透明 `surfaceContainerLowest`（浅 0.86→0.68 / 深 0.78→0.60）+ 1dp 白色细边线 + 9dp 阴影，选中项为半透明 `primaryContainer` 胶囊；液态玻璃为左右 18dp 边距、底部 10dp 的悬浮胶囊（`RoundedCornerShape(50)`，高度 66dp），透明渐变 + `liquidGlassLens` 折射边缘 + 14dp 阴影；`BoxWithConstraints` 计算各 tab 宽度，`Animatable` 驱动 `indicatorIndex`（spring 0.56/280）移动圆形/椭圆 66×44dp 选中块，`stretch` spring（1→0）产生横向拉长/纵向压缩的水滴形变，`ripple` 460ms 扩散环形成水波；`animationsEnabled=false` 时全部 snap 静态。
- **实时滑动折射**（`ui/Theme.kt`、`ui/AppRoot.kt`）：新增 `LocalLiquidMotion: State<Float>`，AppRoot 根部 `pointerInput` 在 `PointerEventPass.Initial` 监听所有指针移动（不消费事件）累加 `(dx+dy)/520` 归一化相位；`liquidGlassLens` 在 draw 阶段读取 `phase + motion*1.35` 计算 flow，驱动扫光带、跟随手指的径向焦散高光与外沿渐变起点，实现滑动页面时玻璃边缘实时变化；`LocalLiquidPhase` 同样以 `State<Float>` 在 draw 阶段读取，避免逐帧重组；动画开关关闭时忽略 motion/phase 保持静态。
- **透明与遮挡**：`GlassBottomBar` 让页面透出底部；全屏弹窗外层/面板沿用 0.4.6 的 `overlayPanelColor()`（近不透明磨砂）与 `surfaceContainerHigh` 0.96 alpha，ModalBottomSheet 默认 scrim 使上层背景稍暗；`liquidGlassLens` 应用于 SettingsCard、ProviderRow、Home 卡片、Editor 卡片与导航面板。


### 0.4.7-beta build 5：液态玻璃透明内部 + 边缘折射修正

- `glassScheme` 液态玻璃 `surfaceContainerLowest/Low/Container/High/Highest/Variant` alpha 降至深 0.06–0.09 / 浅 0.08–0.13，卡片内部近乎完全透明（弹窗仍使用 0.96 的 `surfaceContainerHigh`/`overlayPanelColor()` 保证上层遮挡）。
- `Modifier.liquidGlassLens(shape)` 重写为仅绘制边缘描边（`clipPath` + `drawPath(..., style=Stroke)`）：7dp 内缘折射光带、2.4dp 内亮环、随 phase+motion 移动的边缘高光段、底部暗折射边、1.15dp 渐变外沿；移除顶部内阴影填充、内部扫光矩形与内部焦散圆，不再给组件内部添加背景。
- `GlassBottomBar` 液态玻璃：移除胶囊 `.background(Brush.verticalGradient...)` 与选中液珠背景渐变，仅保留透明区域 + `liquidGlassLens`；阴影降为 5dp；选中液珠由 66×44dp 调大为 84×48dp 透明椭圆（保留 1dp 细边 + lens 边缘），水波环改为纯边框（无填充）；毛玻璃底部导航保持不变。


### 0.4.8-beta 测试版更新检查修复

- `UpdateClient.check` 默认 `currentVersion` 改回 `AppVersion.name`（保留 `-beta` 后缀），Windows `UpdateService.CurrentVersion` 改为 `0.4.8-beta`、`DisplayVersion` 使用 `CurrentVersion(CurrentBuild)`；修复当 Release-Pages beta 渠道 `latestVersion=0.4.7-beta` 而客户端发送数字版本号 `0.4.7` 时 semver 判定 `0.4.7-beta < 0.4.7` 导致不提示更新的问题。beta 构建号递增后旧 0.4.7-beta 与 0.4.6 用户均可检测到 0.4.8-beta。


### 0.4.8-beta build 7：液态玻璃细折射边缘与系统导航透明

- `Modifier.liquidGlassLens` 重写：移除 7dp/2.4dp/1.9dp 白色粗描边与所有内部填充；仅保留 2.2dp 暗/亮斜边线性渐变折射、1.0dp 随 phase+motion 移动的细高光段、1.0dp 底部暗折射边、0.85dp 极细外沿高光；内部完全透明，后方页面文字可透过组件显示。
- `GlassBottomBar` 液态玻璃：完整导航栏移除 `.shadow`、`.clip` 背景、`.liquidGlassLens(shape)` 衬底；选中液珠由 84×48dp 调整为 84×56dp，去掉白色 `.border`，仅保留 `liquidGlassLens(CircleShape)` 细折射边缘；水波环改为 1dp 低透明度纯边框。
- `AppRoot` 玻璃模式 `systemBarBackground = Color.Transparent`：`SystemBarsEffect` 将 `navigationBarColor` 与 `decorView` 背景均设为透明，使系统导航区域透出应用背景，修复毛玻璃首页导航栏后方出现的浅色小白条。


### 0.4.8-beta build 8：液态玻璃导航恢复悬浮胶囊玻璃层

- `GlassBottomBar` 液态玻璃恢复 `GlassBottomBar` 的胶囊层：`Modifier.shadow(10.dp, shape, clip=false).clip(shape).liquidGlassLens(shape)`（透明内部 + 细折射边缘 + 悬浮阴影），底部 padding 增至 14dp，周边不铺背景/底板；保留 84×56dp 无声粗边椭圆透明液珠、水波环、弱化折射边缘与系统导航透明。


### 0.4.8-beta build 9：去除导航阴影层 + 主页左右滑动

- `GlassBottomBar` 移除液态胶囊/毛玻璃导航 `.shadow(...)`（阴影轮廓会透过透明胶囊被看到，形成“背后多一层”并使玻璃显得不透明）；保留 `.clip(shape)` 与 `liquidGlassLens(shape)` 细折射边缘及透明内部。
- `AppRoot` 新增 `MainTabPager`：`HorizontalPager(rememberPagerState)` 承载 HOME/TEMPLATES/SETTINGS；`snapshotFlow { settledPage }` 同步 `vm.navigateTab`，`LaunchedEffect(state.screen)` 在点击底部导航时 `animateScrollToPage`/`scrollToPage`（遵循动画开关）；EDITOR/CONSULT 仍走 `AnimatedContent` 独立分支，从编辑/问诊返回后按当前 screen 重建 pager 初始页。


### 0.4.8-beta build 10：底部导航改为内容上方悬浮层

- **根因**：`AppRoot` 之前把底部导航放在 `Scaffold(bottomBar = ...)` 槽位，Scaffold 会为 bottomBar 预留布局高度并从 content padding 中扣除，导致胶囊所在区域永远只有页面/背景底层（没有可透出的页面内容），视觉上就是“胶囊后面一直多一层空背景”，透明玻璃也无内容可折射。
- `AppRoot` 移除 `Scaffold.bottomBar`，`Scaffold` 仅保留 content；底部导航改为根 `Box` 内 `AnimatedVisibility(Modifier.align(Alignment.BottomCenter))` 的覆盖层（经典 `NavigationBar` 与 `GlassBottomBar` 均如此）。Scaffold content padding 高度仅对应系统栏，不含导航栏高度，因此主页面 `HorizontalPager` 内容延伸至悬浮胶囊后方，透明胶囊可透出滚动中的卡片/文字；胶囊本身仍保留细折射边缘，无背景/阴影衬底。
- Home/Templates/Settings 的 `LazyColumn` `contentPadding.bottom` 32dp→120dp，保证最后一项可滚出悬浮导航遮挡；SnackbarHost 在显示底部导航时上移 92dp。


### 0.4.8 正式版：液态玻璃边框增强与正式版收尾

- `ui/Theme.kt` `Modifier.liquidGlassLens` 加宽并提高对比：暗/亮折射斜边 Stroke 2.2dp→3.4dp，动态折射高光 1.0dp→1.6dp，底部暗折射边 1.0dp→1.4dp，外沿高光 0.85dp→1.3dp；玻璃内部仍不填充，保留透明透出后方页面内容。
- 合并 0.4.7-beta / 0.4.8-beta：底部导航为内容上方悬浮覆盖层（不再占用 `Scaffold.bottomBar`），首页/模板/设置 `HorizontalPager` 左右滑动切换，主页面 LazyColumn 底部留白 120dp，透明胶囊透出后方页面内容。


### 0.4.9-beta：DeepSeek 预设合并、液态玻璃开关与导航、开发者模式

- **DeepSeek-OCR 官方预设合并**（`core/AiTools.kt`）：`OcrPresets` 移除独立官方 vLLM 入口，新增 `deepseek` 预设（`https://api.deepseek.com/v1`，`deepseek-chat`），与 AI 助手 `catalog.aiPresets` 中的 DeepSeek 预设共用同一模型与 Key；原本地 vLLM 预设保留为 `deepseek-ocr-local`；`OnlineOcrClient.isDeepSeekOcr` 增加 `presetId == "deepseek"` 判断。
- **液态玻璃开关**（`ui/LiquidGlassControls.kt`）：`LiquidGlassSwitch` 在 `GLASS_LIQUID` 下用透明玻璃轨道与圆形滑块，切换时 `Animatable` 弹簧位移 + 滑块横向拉伸（小液珠）+ 水波环扩散；其他材质回退 Material3 `Switch`。设置页全部 `Switch` 替换为该组件。
- **病历导航栏液态玻璃与去阴影**（`ui/EditorScreen.kt`）：`FloatingRailIcon` 去掉 `shadowElevation`（0dp），液态玻璃下透明圆底 + `liquidGlassLens(CircleShape)`；`SingleCharRail` 与 `ExpandedSectionRail` 在液态玻璃下 Surface 透明、无边框与阴影，选中项使用 `LiquidDropletHighlight`（弹簧缩放入场 + 水波扩散环 + 透明液珠边缘折射）。
- **当前版本更新内容**（`core/AppVersion.kt` + `ui/SettingsScreen.kt`）：`AppVersion.currentReleaseNotes` 内置当前版本说明，「版本与更新」页新增「查看当前版本更新内容」弹窗。
- **开发者模式**（`core/LocalStore.kt`、`ui/AppViewModel.kt`、`ui/SettingsScreen.kt`）：`dev.mode` 持久化；关于/版本与更新页连续点击版本号 5 次（3.5 秒窗口）开启，设置首页显示「开发者工具」分类；`DeveloperDetail` 提供脱敏诊断信息（设备/版本/外观/数据/存储）复制与分享、刷新、重新检测 OLED、写入测试日志、恢复默认外观、强制检查更新、关闭开发者模式。


### 0.4.9-beta build 14：导航阴影/自动显隐/液珠拖动与下载源选择

- **阴影**：`GlassBottomBar` 胶囊阴影提升至 8dp、alpha 深色 0.68/浅色 0.30；`EditorScreen` 液态玻璃悬浮图标、单字导航条、完整导航栏改用 2dp 低透明度自定义阴影，Surface 阴影置 0。
- **底部导航自动显隐**：`AppRoot` 维护 `bottomBarVisible` 与 `bottomBarActivity`；页面暂停 3.5 秒隐藏，`MainTabPager` 通过 `NestedScrollConnection` 检测纵向滚动方向（向下滚动隐藏、向上滚动显示并重置计时），点击导航/切换页面会短暂显示。
- **液珠拖动**：`GlassBottomBar` 液态胶囊添加 `detectHorizontalDragGestures`，拖动时液珠跟随手指并横向拉伸，松手按连续位置吸附到最近导航项；`LiquidGlassSwitch` 添加水平拖动改变进度，松手按 0.5 阈值切换；`LiquidDropletHighlight` 保持弹簧缩放入场与水波扩散。
- **下载源选择**：`LocalStore` 持久化 `update.source`（auto/s3/github）；`AppState.updateSource` 与 `setUpdateSource` 接入；`UpdateClient.selectDownload` 按偏好从 `downloads` 选择缤纷云或 GitHub 地址并在缺失时回退主源；`startUpdate` 使用所选源下载；设置 → 版本与更新新增来源选择芯片。


### 0.4.9-beta build 15：服务商配置流程与教程

- `ui/SettingsScreen.kt` `ProviderEditDialog`：仅当 `initialProfile == null && initialPresetId == "custom"`（新增自定义配置）时显示「服务商」选择芯片；点击常用服务商或编辑已有配置时隐藏预设选择，只显示当前服务商名称。新配置的模型字段不再自动填入预设模型，改为显示「推荐模型」芯片（点击填入、可手动修改）；各对话框调用方 `initialModel = profile?.model ?: ""`。
- 新增 `core/ProviderGuides.kt`：`ProviderGuide(keyUrl, docsUrl, recommendedModels, tutorial)` 与 `ProviderGuides.forId` 覆盖 DeepSeek、通义千问/百炼、智谱 GLM、Kimi、硅基流动、魔搭、本地 vLLM、系统语音与通用教程；配置弹窗提供「获取 API Key」「平台文档」外链按钮及可展开分步教程。


### 0.4.9-beta build 16：同平台 API Key 共用提醒

- `core/ProviderGuides.kt` 新增 `SavedProviderKey(label, presetId, baseUrl, key)` 与 `ProviderGuides.samePlatform`：按 presetId、Base URL 主机名（忽略路径）及平台家族（DeepSeek/硅基流动/阿里云百炼等）判断两个配置是否属于同一平台。
- `ui/SettingsScreen.kt` `ProviderEditDialog` 新增 `sharedKeys` 参数；AI/OCR/语音三个配置弹窗分别收集其他分类与同分类其他配置已保存的 Key（运行时从 Keystore 解密，仅在内存中传递），弹窗按当前预设/Base URL 过滤同平台项，显示脱敏提示（前 4 后 4 位）与「粘贴「来源」的 API Key」按钮；点击后填入当前 Key 输入框，若已相同则显示已共用。


### 0.4.9 正式版：供应商删除、病历导航液珠拖动与开发者模式标识

- `ui/AppViewModel.kt` `deleteAiProfile` / `deleteOcrProfile` / `deleteVoiceProfile` 允许删除最后一个配置：删除后清空对应列表、删除 Keystore Key 并将设置重置为空自定义配置，不再提示“至少保留一个”。
- `ui/SettingsScreen.kt` `ProviderEditDialog`：已有配置顶部新增醒目「删除配置」按钮，点击弹出二次确认对话框；所有已有配置均显示删除入口，`canDelete = profile != null`。开发者模式不再在版本号旁显示文字；开启时仅在版本号后显示 14dp 扳手 `Icons.Rounded.Build` 图标，`setDeveloperMode(true)` 不再弹出文字提示。
- `ui/EditorScreen.kt`：`SingleCharRail` 与 `ExpandedSectionRail` 增加按压上下拖动：按固定项高度/行高计算目标索引，拖动期间通过 `dragTargetId` 移动液珠高亮并实时 `onJump`/`onScrub`，松手定位或收起；修复单字导航条纵向差值计算错误。


### 0.4.10：禁止删除系统语音内置配置

- `ui/SettingsScreen.kt` `ProviderEditDialog` 新增 `deletable = onDelete != null && canDelete && !isVoiceSystem`，系统语音配置（`presetId == "system"`）不再显示顶部与底部删除入口。
- `ui/AppViewModel.kt` `deleteVoiceProfile` 增加保护：`presetId == "system"` 时提示「系统语音输入为内置配置，不能删除」并返回；其他语音供应商配置仍可正常删除。


### 0.4.11：复选框液玻动画、预览弹窗滚动、更新类型提示与开发者入口限制

- `ui/SettingsScreen.kt`：移除「版本与更新」页面的版本号连点计数逻辑，仅「关于」页保留连点开启开发者模式；设置首页更新副标题去掉「渠道」字样。
- `ui/LiquidGlassControls.kt` 新增 `LiquidGlassCheckbox`：液态玻璃下为 24dp 透明圆角玻璃方框，勾选/取消时对勾 `Animatable` 弹簧缩放、外框水波扩散、整体轻微拉伸；非液态玻璃回退 Material3 `Checkbox`。自定义模块、病历问诊清单、章节模板与会话条款页的 `Checkbox` 全部替换。
- `ui/RecordPreviewDialog.kt`：弹窗 Column 增加 `verticalScroll`，预览图区域最大高度 560dp→480dp，底部说明文字可完整显示。
- `ui/UpdateSheet.kt` / `ui/AppViewModel.kt`：徽标与“当前已是最新版本”提示按 `latestVersion` 是否含 beta 判断版本类型，显示「最新版本：正式版/测试版」。


### 0.4.12：问诊清单删除线左→右动画

- `ui/EditorScreen.kt` 问诊清单项移除 `TextDecoration.LineThrough`，改为 `animateFloatAsState` 驱动 `drawWithContent` 绘制：勾选时进度 0→1 在文本中线从左向右划出删除线，取消勾选时 1→0 反向收回；动画关闭时使用 `snap()` 即时切换。


### 0.4.13：多行问诊清单删除线

- `ui/EditorScreen.kt` 问诊清单项记录 `TextLayoutResult`（`onTextLayout`），`drawWithContent` 按 `lineCount` 遍历：计算每行可见字符数，按整体进度从左向右逐行绘制删除线，起始/结束 x 使用 `getHorizontalPosition` 与 `getLineLeft/Right`，y 取各行的垂直中心 `(getLineTop+getLineBottom)/2`，多行文本每行均有独立删除线；取消勾选时进度反向收回。


### 0.4.14-beta：液态玻璃按钮/容器/标签涟漪与模板

- 新增 `ui/LiquidGlassTemplate.kt`：`Modifier.liquidGlassTouch(shape)` 在 `PointerEventPass.Initial` 观察按下位置并绘制触点径向渐变涟漪与边框正弦水波（含 `drawLiquidWaveEdge` 四边波纹）；`LiquidGlassButton`、`LiquidGlassContainer`、`LiquidGlassTag` 在液态玻璃下使用透明/微着色玻璃底 + `liquidGlassLens` + `liquidGlassTouch` + `pressScale`，非液态玻璃回退 Material3 组件。
- `ui/Theme.kt` `liquidGlassLens` 追加 `drawLiquidWaveEdge` 持续水滴波纹；深色模式 `DarkColors.background/surface` 与 `GlassBackdrop` 深色分支改为纯黑，去掉深色彩色光斑、渐变与高光。
- 外观预览区改用 `LiquidGlassContainer` + `LiquidGlassButton` + `LiquidGlassTag`；`Components.kt` 的 `ActionChip`、`SelectChip`、`StatusBadge` 在液态玻璃下透明边缘玻璃化并接入 `liquidGlassTouch`。
- 导出模板 `docs/liquid-glass-template.html`（独立 HTML/CSS/JS；`.lg` 玻璃底 + `::before` SVG feTurbulence 波纹边框 + 指针位置 `.lg-ripple`）。


### 0.4.14-beta build 2：胶囊边缘点击水波与深色文字颜色修复

- `ui/LiquidGlassTemplate.kt`：`LiquidGlassButton`/`LiquidGlassContainer`/`LiquidGlassTag` 默认形状改为 `RoundedCornerShape(50)` 胶囊形；`liquidGlassTouch` 不再绘制常驻正弦波纹，仅在按压涟漪有效期内沿 `PathMeasure` 轮廓绘制边框水波描边与 10 颗流动小水滴；`Theme.kt liquidGlassLens` 移除常驻 `drawLiquidWaveEdge`。
- `ui/Theme.kt` `EasyCaseTheme` 在 `MaterialTheme` 内通过 `CompositionLocalProvider(LocalContentColor provides scheme.onBackground)` 提供主题文字色，避免透明玻璃 `Scaffold`/`Surface` 下 `contentColorFor()` 返回 Unspecified 导致默认文字回退黑色；`HomeScreen` HeroCard 深色判断改用 `LocalAppDarkTheme`。
- `ui/Components.kt` `SelectChip` 液态玻璃选中色 alpha 0.28→0.62，contentColor 选中为 onPrimary，胶囊形并带点击涟漪；`ActionChip` 胶囊形。
- `docs/liquid-glass-template.html` 同步改为胶囊形，边框波纹仅在 `.pressed` 时触发。


### 0.4.14-beta build 3：外观预览与主页导航交互修复

- `SettingsScreen.kt` 外观预览 `LiquidGlassContainer` 形状由 `RoundedCornerShape(50)`（大椭圆）改回 `RoundedCornerShape(18.dp)` 圆角卡片。
- `Components.kt` `SelectChip` 液态玻璃选中色 alpha 0.62→0.78，使主题色更完整覆盖胶囊外轮廓（界面材质「液态玻璃」、年龄单位「岁」等）。
- `GlassBottomBar.kt`：标签点击使用 `clickable(interactionSource, indication = null)` 去掉 Android 默认黑色 ripple；外层 `pointerInput` 在 `PointerEventPass.Initial` 监听按下/抬起并通过 `onInteraction` 通知；`AppRoot` 增加 `bottomBarInteracting`，触摸/拖动期间暂停 3.5 秒自动隐藏计时，松手后重新计时。


### 0.4.14-beta build 4：选择标签整块渐变填充与打钩动画

- `ui/Components.kt` `SelectChip` 液态玻璃分支改为自定义 `Box`：`clip(RoundedCornerShape(50))` + `drawBehind` 先绘制玻璃底色，再按 `animateFloatAsState` 的 `fillProgress`（tween 280ms FastOutSlowInEasing）用 `Brush.linearGradient(primary alpha 0.92→0.78→0.66)` 铺满整个胶囊轮廓；依次叠加 `liquidGlassLens`、`liquidGlassTouch`、`pressScale` 与无默认 ripple 的 `clickable`。
- 选中对勾采用与 `LiquidGlassCheckbox` 一致的 `spring(dampingRatio=0.48, stiffness=300)` 缩放 + 透明度动画；文字与图标颜色随选中切换为 `onPrimary`。


### 0.4.14 正式版：选择标签固定打钩位与稳定发布

- `ui/Components.kt` `SelectChip` 非液态与液态分支均改为固定 14dp 打钩占位 `Box`，内部仅对勾图标做弹簧缩放/显现，保证选中/取消时标签宽度与文字位置不变。
- 合并 0.4.14-beta build 1–4 内容，正式版版本号 `0.4.14(20261231005)`。


### 0.4.14 build 20261231006：操作标签整块渐变填充

- `ui/Components.kt` `ActionChip` 液态玻璃分支重写为自定义 `Box`：`clip(RoundedCornerShape(50))` + `drawBehind` 以 `secondaryContainer` 78% 底色与线性渐变（88%→66%）铺满整个胶囊外轮廓，再叠加 `liquidGlassLens`、`liquidGlassTouch`、`pressScale` 与无默认 ripple 的 `clickable`；病历页「标记为已完成」「导出 / 复制」等操作标签不再出现色块被限制在内部的问题。
