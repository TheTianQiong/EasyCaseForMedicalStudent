# 易病历 EasyCase

面向医学生与规培医师的**病历采集、书写训练与 AI 质控工具**。先开发 Android 与 Windows 两端（未来可扩展到 iOS / macOS），共享同一套科室模板、病历数据格式、审核规则与 AI 协议。

- 当前版本：`0.4.14(20261231006)`（正式版；统一格式：`主版本.次版本.修订(YYYYMMDD当日序号)`）
- 源码仓库：<https://github.com/TheTianQiong/EasyCaseForMedicalStudent>
- 发布页：<https://release.878624.xyz/easycase>
- GitHub Release：<https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/tag/v0.4.14>
- 应用 ID：`easycase`

## 下载

| 平台 | 缤纷云（主源，推荐） | GitHub（镜像源） | 说明 |
| --- | --- | --- | --- |
| Android 8.0+ | [easycase-0.4.14-android.zip](https://software-release.s3.bitiful.net/easycase/easycase-0.4.14-android.zip) | [GitHub 下载](https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/download/v0.4.9-beta/easycase-0.4.14-android.zip) | ZIP 内含 `easycase-0.4.14.apk`，解压后安装 |
| Windows 10/11 x64 | [easycase-0.4.14-windows-x64.zip](https://software-release.s3.bitiful.net/easycase/easycase-0.4.14-windows-x64.zip) | [GitHub 下载](https://github.com/TheTianQiong/EasyCaseForMedicalStudent/releases/download/v0.4.9-beta/easycase-0.4.14-windows-x64.zip) | 自包含运行时，解压后运行 `EasyCase.exe` |

校验值见 [`release/checksums-0.4.14.json`](release/checksums-0.4.14.json) 与发布说明 [`docs/release-notes-0.4.14.md`](docs/release-notes-0.4.14.md)（0.4.14-beta 见 [`release/checksums-0.4.14-beta.json`](release/checksums-0.4.14-beta.json)，0.4.13 见 [`release/checksums-0.4.13.json`](release/checksums-0.4.13.json)，0.4.12 见 [`release/checksums-0.4.12.json`](release/checksums-0.4.12.json)，0.4.11 见 [`release/checksums-0.4.11.json`](release/checksums-0.4.11.json)，0.4.10 见 [`release/checksums-0.4.10.json`](release/checksums-0.4.10.json)，0.4.9 见 [`release/checksums-0.4.9.json`](release/checksums-0.4.9.json)，0.4.9-beta 见 [`release/checksums-0.4.9-beta.json`](release/checksums-0.4.9-beta.json)，0.4.8 见 [`release/checksums-0.4.8.json`](release/checksums-0.4.8.json)，0.4.8-beta 见 [`release/checksums-0.4.8-beta.json`](release/checksums-0.4.8-beta.json)，0.4.7-beta 见 [`release/checksums-0.4.7-beta.json`](release/checksums-0.4.7-beta.json)，0.4.6 见 [`release/checksums-0.4.6.json`](release/checksums-0.4.6.json)，0.4.6-beta 见 [`release/checksums-0.4.6-beta.json`](release/checksums-0.4.6-beta.json)，0.4.5 见 [`release/checksums-0.4.5.json`](release/checksums-0.4.5.json)，0.4.4 见 [`release/checksums-0.4.4.json`](release/checksums-0.4.4.json)，0.4.3 见 [`release/checksums-0.4.3.json`](release/checksums-0.4.3.json)，0.4.2 见 [`release/checksums-0.4.2.json`](release/checksums-0.4.2.json)，0.4.1 见 [`release/checksums-0.4.1.json`](release/checksums-0.4.1.json)，0.4.0 见 [`release/checksums-0.4.0.json`](release/checksums-0.4.0.json)，0.3.9 见 [`release/checksums-0.3.9.json`](release/checksums-0.3.9.json)，0.3.8 见 [`release/checksums-0.3.8.json`](release/checksums-0.3.8.json)，0.3.7 见 [`release/checksums-0.3.7.json`](release/checksums-0.3.7.json)，0.3.6 见 [`release/checksums-0.3.6.json`](release/checksums-0.3.6.json)，0.3.5 见 [`release/checksums-0.3.5.json`](release/checksums-0.3.5.json)，0.3.3 见 [`release/checksums-0.3.3.json`](release/checksums-0.3.3.json)，0.3.2 见 [`release/checksums-0.3.2.json`](release/checksums-0.3.2.json)，0.3.1 见 [`release/checksums-0.3.1.json`](release/checksums-0.3.1.json)，0.3.0 见 [`release/checksums-0.3.0.json`](release/checksums-0.3.0.json)，0.2.0 见 [`release/checksums-0.2.0.json`](release/checksums-0.2.0.json)，0.1.0 见 [`release/checksums.json`](release/checksums.json)）。标准病历导出示例：[PDF](docs/samples/easycase-sample-record.pdf)、[多页 PDF](docs/samples/easycase-sample-record-multipage.pdf)、[PNG 长图](docs/samples/easycase-sample-record.png)。首次使用前需阅读并同意[用户使用条款与隐私说明](docs/TERMS.md)。

> ⚠️ 本工具用于医学教学与病历书写训练，**不替代医院电子病历系统、上级医师诊疗决策及临床规范**。AI 生成内容可能不准确，必须逐项核实后使用；临床警示仅作提醒，危急情况请立即按临床规范处置。

---

## 功能总览

| 模块 | 说明 |
| --- | --- |
| 12 个科室模板 | 内科通用、呼吸内科、心血管内科、消化内科、神经内科、内分泌科、普外科、骨科、妇科、产科、儿科、急诊科；每个模板有专属的专科问诊、专科查体、辅助检查提示、红旗预警、鉴别诊断思路与质控要点 |
| 章节模板定制 | 每个科室模板可在「科室模板 → 定制章节模板」选择**任意内置章节**（主诉、现病史、专科问诊、既往史、个人史、婚育史/月经史、家族史、生命体征、体格检查、专科查体、辅助检查、诊断与依据、诊疗计划等）按本院格式修改：章节标题/说明、字段增删与上下排序、字段名称、填写方式（多行/单行/数字/小数/日期/单选/多选/自动计算）、单选/多选选项、必填开关、一键正常/默认值、快捷短语、提示/占位/单位；支持按章节「恢复默认」。修改仅本机保存（`override.<sectionId>`，兼容旧 `override.pe`），不修改内置模板、不随同步/扫码迁移；保留字段 ID 时已有病历内容继续保留，自动计算字段（如 BMI）保留公式 |
| 模板自定义模块 | 在模板页为任意科室模板添加**自定义模块**（内置预设：案例摘要、学习收获、带教点评、空白模块；也可自由增删字段，支持单行/多行文本、数字、小数、单选、多选、必填、提示、示例、单位与选项），保存后立即出现在病历填写页，并参与质控统计、AI 上下文与标准病历导出 |
| 首次使用条款 | 首次启动（或条款版本更新后）展示完整的《用户使用条款与隐私说明》（19 节：医疗免责、隐私保护、AI、OCR、同步、责任限制等），需阅读同意后方可使用；设置内可随时查看（修复 Android 设置内打开使用条款因嵌套滚动导致的闪退） |
| 外观与主题 | 白天 / 黑夜 / 跟随系统；7 个预设主题色 + 跟随系统主题色；**Android 界面材质**：经典纯色 / 毛玻璃（稍透的磨砂底部导航栏 + 顶部圆角/细边线，页面背景微透，上层弹窗背景稍暗）/ 液态玻璃（组件内部透明、不填充背景，去掉白色粗边，只在细窄圆角边缘绘制折射斜边/细高光并随滑动实时变化，后方文字可透过玻璃看到；主页底部为真正叠在页面内容上方的悬浮胶囊玻璃层（不再占用 Scaffold.bottomBar 留出空背景，页面内容可延伸到胶囊后方并透过透明玻璃显示；无阴影层/无底部衬底；首页/模板/设置支持左右滑动切换），选中 84×56dp 椭圆透明液珠，切换带弹簧拉伸与水滴波纹，参考 shuding/liquid-glass）；**纯黑模式（OLED）**：扩展面板信息与品牌机型判断检测 OLED，可选自动/开启/关闭；**动画效果开关**：可关闭页面切换、导航、折叠、按钮和液态流动动画；**导航栏样式**：单字导航条或可拖动悬浮图标 |
| 病史采集 | 患者基本信息（含民族）、主诉、现病史、既往史、个人史、婚育史/月经史、家族史及科室结构化问诊；**引导式现病史采集**（默认收起，仅在点击「引导式采集」后展开；起病时间提供**数字病程输入框 + 单位**，数字键盘输入）一键合成草稿；现病史示例中的数字用 `{{num}}` 占位，点击示例时弹出**数字键盘**依次填入每个数字（如“患者于（数字）天前无明显诱因出现”→ 输入数字后自动写成“患者于3天前无明显诱因出现”） |
| 病历页快速导航与折叠 | 字段标题不再显示「预填 X」；章节标题、字段标题、常用预填项均支持**收起/展开**（预填项默认收起），快捷操作区提供**收起全部/展开全部**；多行文本及长文本字段提供**窗口编辑**（独立弹窗、字数统计、上下标工具栏，Windows 同时支持语音输入）。**Android 单字导航条**：滚动时出现，停止滚动约 3 秒后自动隐藏；点击展开完整非单字导航栏，选择位置后或约 3.5 秒无操作后自动收起并隐藏；支持按住大项向左滑/长按展开二级小项面板（约 4 秒无操作收起）；也可切换为可拖动悬浮图标样式；**Windows**：左侧病历目录支持展开字段小项、已填 ✓、点击定位与当前章节高亮 |
| 界面动画与交互反馈 | Android：页面切换、底部导航栏显隐、导航展开/收起、二级面板、透明度切换、章节/字段/预填项折叠动画与按钮按压缩放反馈；Windows：页面切换与目录/表单布局过渡。**正文上下标**：支持 Unicode 上下标（×10⁹/L、SpO₂、m² 等），长文本编辑提供上标/下标/常用符号按钮，输入 `10^9`、`10^-9`、`SpO_2`、`H_{2}O` 等保存时自动转换为 Unicode 上下标（两端） |
| AI 综合智能问诊 | 病历采集页入口位于**主诉与现病史之间**；填写主诉后进入「AI 引导式问诊」页，**一次会话**围绕主诉逐项问清**现病史、专科问诊（`*_focus`）、既往史、个人史、婚育史/月经史、家族史及儿科病史**等（不询问主诉/查体/辅助检查/诊断/计划）；**一次只问一个单一问题**（不重复、多问自动重试，仍重复时本地按未覆盖字段补充提问，最多 24 问）；可直接回答的选项带「直接下一步」点击即提交；页面提供**分章节、按字段可编辑草稿**（`_consult.drafts`，兼容迁移旧 `_consult.draft`），每轮增量更新并保留手动修改；问清后可**一次性写入全部非空草稿字段**，已有不同内容时列出冲突字段二次确认；记录保存在 `_consult.log`（不进入正文/导出/AI 上下文） |
| 问诊清单 | 类似 Mini-CEX / OSCE 自查表，按分组勾选重点与常规条目；勾选状态仅本机保存、不进入病历正文，未确认的重点条目会进入自动检查提醒 |
| 体格检查 | 生命体征（T/P/R/BP/SpO₂，身高体重自动计算 BMI）；全面系统查体：一般情况、皮肤黏膜、浅表淋巴结、头部（头颅、眼、耳、鼻、口腔）、颈部、胸廓、肺脏、心脏、腹部、腹部器官（肝胆脾肾膀胱）、肛门直肠、外生殖器、脊柱四肢、神经系统（各科模板按专科检查分工保留/省略对应项）；每个字段均有正常描述与快捷异常短语；**一键正常** + 快捷异常短语追加；清空本节二次确认；可在模板页按本院格式自定义查体模板 |
| 离线自动检查 | 必填项/患者基本信息完成度、生命体征异常（参考范围）、主诉缺少持续时间、现病史过简、重点问诊未确认、**科室红旗规则**（支持否定词识别，如“无胸痛”不触发） |
| AI 使用统计与设备情况 | 两端「设置 → AI 助手」提供 AI 使用情况统计：AI 使用总量、成功/失败、请求命中率、输入/输出字符及输出输入比、建议采纳率、平均/累计耗时；柱状图（各 AI 项目调用次数）、折线图（最近 14 天趋势）、圆饼图（各功能占比）及按病历模板统计；**使用设备情况**：按设备调用量圆饼图 + 每台设备卡片（设备名称、平台、本机标识、调用次数/占比、成功/失败、输入/输出字符、耗时、建议采纳、最近使用日期与同步时间）；开启「同步 AI 使用统计」后通过云端 `ai-usage.json` 按设备汇总（各设备只更新自身条目，统计仅含次数/字符/耗时与设备名/平台，不保存提问/回复正文或 Key） |
| AI 助手 | 自备 API Key（OpenAI 兼容接口）：**审核病历**、**补全空白**、**润色文字**、**病历问答**、**支持现病史智能问诊**；结果按字段给出可逐项/一键应用的修改建议（均需人工核对）；支持 DeepSeek、通义千问、智谱 GLM、Kimi、硅基流动、自定义；**常见服务商列表**：已配置供应商自动置顶并标记当前使用，点击任意一行可弹窗修改名称/接口/模型/temperature/API Key 或删除，列表末尾「＋ 新增配置」；AI/OCR/语音均支持多供应商配置与独立加密 Key |
| 拍照识病历 | 离线 OCR：Android ML Kit 中文 OCR / Windows 系统 OCR；**在线 AI OCR**：阿里云百炼 Qwen-VL-OCR / Qwen-VL、DeepSeek-OCR（官方模型 `deepseek-ai/DeepSeek-OCR`：硅基流动 / 魔搭 / 官方 vLLM 自建，按官方 Free OCR / Convert the document to markdown 提示词调用并清理 grounding 标记）、或自定义兼容视觉模型；支持 PNG / JPG / PDF 文件（PDF 最多前 10 页渲染、修正照片方向、一次性读取文件修复无法读取图片问题），识别文字可校对后交给 **AI 整理并完善病历**，或填入现病史；OCR 供应商同样改为常见服务商列表（已配置置顶、点击修改、末尾新增配置） |
| 辅助检查附件与解析 | 病历「辅助检查」章节新增报告附件：可添加实验室检查或影像学检查的 **PNG / JPG / PDF** 文件，复制保存到本机病历存档（不上传云端），显示名称/类型/大小/日期与解析状态；支持离线 OCR 或在线 AI OCR（含 DeepSeek-OCR）逐页解析，结果可编辑、保存，可**填入辅助检查结果**或**交给 AI 整理病历**；删除附件同时清理存档文件 |
| 语音输入 | 病历文本字段、引导式采集与智能问诊回答旁均有「语音输入」：支持系统语音识别（Android 系统听写 / Windows 中文语音识别）与在线语音转写（硅基流动 SenseVoice / OpenAI 兼容 `/audio/transcriptions`），自动追加并补中文逗号 |
| 同步与备份 | **WebDAV / S3 兼容存储**同步病历（`records.json` 按更新时间合并）与设置（`settings.json`：外观、AI 接口、OCR/语音、更新渠道、同步配置）；**删除墓碑同步**：本地删除病历记录 `{id, deletedAt}` 并同步到云端 `deleted.json`，自动/手动同步时清理其他设备旧副本、避免已删除病历被重新下载（删除后新建/编辑且更新时间更新者优先）；可选同步 API Key；测试连接、立即同步、启动自动同步；凭证加密保存在本机；**在线病历管理**：在「同步与备份」读取云端 `records.json`/`deleted.json` 与本机逐份对比，圆饼图区分仅本地/仅云端/本地云端一致/本地云端不一致并显示数量与占比，每份病历显示最近修改时间（两端不一致时同时显示本地与云端修改时间），支持按病历**上传**（覆盖云端副本并清除对应墓碑）、**拉取**（覆盖本机副本并清除本地墓碑）与**删除**（同时清理本机与云端并写入相同删除记录，其他设备同步后也不会恢复）；**AI 用量同步**：开启「同步 AI 使用统计」（默认开启）后读写云端 `ai-usage.json`（`AiUsageSyncEnvelope`：`devices[]` 每台设备一条快照，本机始终以自身统计为准、其他设备取 `updatedAt` 较新者），跨设备汇总 AI 统计与设备情况 |
| 扫码同步设置 | Windows「设置 → 扫码同步设置」生成二维码（**默认隐藏，点击「显示二维码」才生成**；默认可包含 API Key 与同步密码/密钥一次配好手机）；Android 拍摄/选择二维码图片或粘贴 `ECASE1:` 同步码即可应用 |
| 标准病历导出 | **300 DPI 高清 PDF（A4 多页）** 与 **PNG 长图**：顶部基本信息**两栏无框排版**（左栏姓名/性别/年龄/民族/婚姻/出生地/职业/现住址，右栏入院日期/记录日期/病史陈述者/可靠程度/科室病区/床号/记录者；无中间竖线与下方横线），其后单栏；主诉、现病史、既往史等采用「**标题：**内容」行内加粗格式；「体格检查」「专科情况」「辅助检查」居中标题，「体格检查」生命体征以 **4 栏无框表格**分栏显示，每格为行内加粗格式「**体温（T）：**36.5℃」「**脉搏（P）：**82次/分」「**呼吸（R）：**18次/分」「**血压（BP）：**128/78mmHg」「**血氧饱和度（SpO₂）：**98%」「**身高：**165cm」「**体重：**60kg」「**BMI：**22.0kg/m²」，其后各系统查体均为「**字段名：**内容」行内加粗格式（含全面查体字段或用户自定义查体模板）；上方「初步诊断」与「诊断依据」左边缘平齐，并在「诊疗计划」后再补一个整体靠右的「初步诊断」（与「医师签名」左边缘平齐）；续页页眉「入院记录 + 姓名」、居中页码、首行缩进与行首避头点；**点击右上角分享/导出可先预览标准病历图片**（Android 预览后可一键分享 300 DPI 图片；Windows 预览后可保存 300 DPI PNG/PDF 或进入更多导出）；另支持纯文本复制/分享、结构化 `.json` 导出与全量备份/导入，可在 Android 与 Windows 间互导 | 正文支持 Unicode 上下标（科学记数法 ×10⁹/L、SpO₂、m² 等）。
| 运行日志 | 两端均在「设置 → 运行日志」查看、复制、分享/导出、清空脱敏后的标准运行日志；自动记录设备与运行信息、页面与病历操作、AI/OCR/语音/同步/更新/导出等关键节点及崩溃堆栈；姓名、手机号、身份证号、API Key、密码、Token、病历正文等敏感信息自动脱敏；按天写入、2 MB 轮转、最多保留 7 个文件 |
| 设置大项化 | 设置首页为 10 个大项（外观、AI 助手、OCR 与语音输入、扫码同步设置、同步与备份、数据管理、版本与更新、运行日志、使用条款、关于），点击进入详情、返回收起 |
| 关于与项目/作者信息 | 「设置 → 关于」显示项目名称与简介、项目仓库、发布页、问题反馈地址，以及作者 TheTianQiong（天穹）与 GitHub 主页；提供「GitHub 仓库」「发布页」「问题反馈」「作者 GitHub 主页」按钮，点击用系统浏览器打开（Android `LocalUriHandler` / Windows 系统默认浏览器） |
| Android 界面修复 | 修复病历内容页底部与首页导航栏等高的黑色遮挡条（全窗口主题背景 + 导航栏颜色统一）；AI 助手由 ModalBottomSheet 改为底部对齐 Dialog，解决滑到底部后持续抖动并补充系统栏/输入法 insets |
| 版本与更新 | 稳定版（stable）/ 测试版（beta）渠道可切换；启动时自动检查更新可开关；下载 ZIP → 校验 SHA-256 → 安装（Android 解压 APK 调起安装器；Windows 自替换脚本重启）；同时提供 S3 主源与 GitHub 镜像源；**Windows 检查更新修复**：启动静默检查不再阻塞/吞掉手动点击，手动检查显示进度弹窗并可取消、完成后显示最新版本或错误原因；主更新源 10 秒超时后自动切换 GitHub Releases 备用源（读取资产 SHA-256 digest 校验），不再出现点击按钮无反应 |

## 界面预览

| Android | Windows |
| --- | --- |
| ![Android 首页](docs/screenshots/android-home.png) | ![Windows 工作台](docs/screenshots/windows-home.png) |
| ![Android 病历编辑](docs/screenshots/android-editor.png) | ![Windows 病历编辑与 AI 抽屉](docs/screenshots/windows-editor.png) |
| ![Android 自动检查与 AI 助手](docs/screenshots/android-ai-check.png) | ![Android 问诊清单](docs/screenshots/android-checklist.png) |
| ![Android 拍照识别文字](docs/screenshots/android-ocr.png) | ![标准病历导出版式预览](docs/screenshots/standard-record-preview.png) |
| ![Android 设置大项](docs/screenshots/android-settings-hub.png) | ![Android 外观与主题色](docs/screenshots/android-appearance.png) |
| ![Android AI 现病史智能问诊](docs/screenshots/android-ai-consult.png) | ![Android 现病史数字病程输入](docs/screenshots/android-hpi-numeric.png) |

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
- 同时把 `shared/legal/terms.json`（用户使用条款）复制到两端 assets/Assets。

### 2. Android（需要 JDK 17+、Android SDK 37、Gradle 9.6.1）

```bash
cd android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
# 产物：android/app/build/outputs/apk/release/app-release.apk
```

- 依赖包含 ML Kit 中文文字识别（`com.google.mlkit:text-recognition-chinese:16.0.1`，模型内置，离线可用）与 ZXing core（离线识别二维码），APK 因此约 55 MB。
- API Key（AI、在线 OCR、语音转写）与 WebDAV/S3 同步凭证均使用 Android Keystore（AES-GCM）加密后保存在本机 SharedPreferences。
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

## AI、OCR、语音与隐私

- AI 入口：`设置 → AI 助手`，选择服务商（预设 DeepSeek / 通义千问 / 智谱 GLM / Kimi / 自定义），填写 Base URL、模型名与 API Key，可“测试连接”。请求为 `POST {BaseURL}/chat/completions`（非流式，temperature 建议 0.1–0.3）。
- **发送给 AI 的内容不包含**：患者姓名、出生地、现住址、实习医院/科室/病区、床号、记录者；仅包含性别、年龄、职业、婚姻、病历字段文本、模板质控要点、问诊清单完成情况，以及你主动提交的问答、OCR 识别文字与智能问诊回答。
- 在线 OCR：`设置 → OCR 与语音输入`，预设阿里云百炼 Qwen-VL-OCR / Qwen-VL、DeepSeek-OCR（第三方/自建）、自定义；请求为 OpenAI 兼容视觉 `chat/completions`（`image_url` base64 图片）。离线 OCR 不上传图片；在线 OCR 会上传压缩后的图片。
- 语音输入：`设置 → OCR 与语音输入`，可选系统语音识别（无需配置）或在线转写（硅基流动 SenseVoice / 自定义 OpenAI 兼容 `/audio/transcriptions`）；在线转写会录制 WAV/M4A 音频并上传。
- API Key 与同步凭证：Windows 用 DPAPI（当前用户）分别写入 `secrets.dat`、`ocr-secret.dat`、`voice-secret.dat`、`sync-secrets.dat`（位于 `%LOCALAPPDATA%\EasyCase`）；Android 用 Keystore AES-GCM 保存。**Key 不写入病历备份，运行日志只记录“是否已配置”并对密钥类字段自动脱敏，且不会提交到仓库**。
- 同步与扫码：WebDAV/S3 同步默认只同步非密钥设置；开启「同步设置时包含 API Key」后 API Key 以明文写入远端 `settings.json`。扫码同步的二维码**默认隐藏**、点击「显示二维码」才生成，默认可包含 API Key 与同步密码/密钥（可取消勾选），请勿公开分享二维码或同步码。
- 未配置 API Key 时，所有本地功能（模板、问诊清单、自动检查、离线 OCR、标准病历 PDF/PNG 导出）均可正常使用，AI / 在线功能会提示去配置。

## 版本号与更新

- 统一格式：`主版本.次版本.修订(YYYYMMDD当日序号)`，测试版加 `-beta`（如 `0.4.8-beta(20261230010)`），正式版不带后缀（如 `0.4.8(20261230011)`）；版本源为 `version.properties`。
- Android：`versionName=0.4.14`，`BuildConfig.BUILD_NUMBER=20261231005`；`versionCode = YYYYMMDD×100 + 当日序号`（如 `2026123105`，满足 Android ≤ 2,100,000,000 的限制）。
- Windows：`UpdateService.CurrentVersion/CurrentBuild` 与 `.csproj` 的 `InformationalVersion` 保持一致。
- 更新检查：`GET https://release.878624.xyz/api/v1/check?app=easycase&platform=android|windows&channel=stable|beta&currentVersion=0.4.14&currentBuild=20261231005`（可从“工作台 / 设置 → 版本与更新”切换正式版/测试版并开关启动自动检查）。
- 客户端行为：下载更新 ZIP → 校验 SHA-256 → Android 解压 APK 并调起系统安装器（需允许“安装未知应用”）；Windows 解压后由 PowerShell 脚本等待进程退出、robocopy 覆盖当前程序目录并重启（病历数据位于 `%LOCALAPPDATA%\EasyCase`，不受影响）。
- 发布物（缤纷云禁止直接下载 APK，故 Android 以 ZIP 分发）：
  - `release/easycase-0.4.14-android.zip`（内含 `easycase-0.4.14.apk`）
  - `release/easycase-0.4.14-windows-x64.zip`（解压后运行 `EasyCase.exe`）
- 下载源：缤纷云 S3（`https://software-release.s3.bitiful.net/easycase/…`）为主源，GitHub Release 为镜像源，发布页 `/easycase` 同时展示。详见 [docs/RELEASE.md](docs/RELEASE.md)。

## 文档

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 双端架构、模块划分、共享规则、同步/扫码/语音/OCR 实现与后续 iOS/macOS 方案
- [docs/DATA_FORMAT.md](docs/DATA_FORMAT.md) — 模板 catalog、病历记录、导入导出、同步文件、扫码同步码与标准病历版式
- [docs/AI_PROTOCOL.md](docs/AI_PROTOCOL.md) — AI 请求/JSON 响应协议、脱敏规则、各模式提示词、智能问诊、在线 OCR 与语音转写协议
- [docs/RELEASE.md](docs/RELEASE.md) — 打包、校验值、S3/GitHub 发布与 Release-Pages 配置
- [docs/TERMS.md](docs/TERMS.md) — 用户使用条款与隐私说明（与 `shared/legal/terms.json` 同步生成）
- [docs/release-notes-0.4.14.md](docs/release-notes-0.4.14.md) / [docs/release-notes-0.4.14-beta.md](docs/release-notes-0.4.14-beta.md) / [docs/release-notes-0.4.13.md](docs/release-notes-0.4.13.md) / [docs/release-notes-0.4.12.md](docs/release-notes-0.4.12.md) / [docs/release-notes-0.4.11.md](docs/release-notes-0.4.11.md) / [docs/release-notes-0.4.10.md](docs/release-notes-0.4.10.md) / [docs/release-notes-0.4.9.md](docs/release-notes-0.4.9.md) / [docs/release-notes-0.4.9-beta.md](docs/release-notes-0.4.9-beta.md) / [docs/release-notes-0.4.8-beta.md](docs/release-notes-0.4.8-beta.md) / [docs/release-notes-0.4.7-beta.md](docs/release-notes-0.4.7-beta.md) / [docs/release-notes-0.4.6.md](docs/release-notes-0.4.6.md) / [docs/release-notes-0.4.6-beta.md](docs/release-notes-0.4.6-beta.md) / [docs/release-notes-0.4.5.md](docs/release-notes-0.4.5.md) / [docs/release-notes-0.4.4.md](docs/release-notes-0.4.4.md) / [docs/release-notes-0.4.3.md](docs/release-notes-0.4.3.md) / [docs/release-notes-0.4.2.md](docs/release-notes-0.4.2.md) / [docs/release-notes-0.4.1.md](docs/release-notes-0.4.1.md) / [docs/release-notes-0.4.0.md](docs/release-notes-0.4.0.md) / [docs/release-notes-0.3.9.md](docs/release-notes-0.3.9.md) / [docs/release-notes-0.3.8.md](docs/release-notes-0.3.8.md) / [docs/release-notes-0.3.7.md](docs/release-notes-0.3.7.md) / [docs/release-notes-0.3.6.md](docs/release-notes-0.3.6.md) / [docs/release-notes-0.3.5.md](docs/release-notes-0.3.5.md) / [docs/release-notes-0.3.3.md](docs/release-notes-0.3.3.md) / [docs/release-notes-0.3.2.md](docs/release-notes-0.3.2.md) / [docs/release-notes-0.3.1.md](docs/release-notes-0.3.1.md) / [docs/release-notes-0.3.0.md](docs/release-notes-0.3.0.md) / [docs/release-notes-0.2.0.md](docs/release-notes-0.2.0.md) / [docs/release-notes-0.1.0.md](docs/release-notes-0.1.0.md) — 发布说明

## 已知限制与后续方向

- AI 审核/补全/润色/智能问诊与在线 OCR 的质量取决于所用模型；请优先选择支持稳定 JSON 输出 / 图片输入的模型，并始终人工核对后再用于学习或临床文书。手写识别效果以实际模型为准，建议使用阿里云百炼 Qwen-VL-OCR 或专门的 DeepSeek-OCR 服务。
- 离线 OCR 依赖：Windows 系统“中文(简体)”OCR 可选功能；Android 内置 ML Kit 中文模型。未安装时可改用在线 OCR。
- 语音输入：Windows 系统语音识别需要中文(简体)语音识别语言包；Android 系统语音识别依赖设备语音服务。不可用时可改用在线语音转写（需自备 Key）。
- 同步采用「较新版本优先」合并（在线病历管理中的上传/拉取/删除为显式单条操作）；多设备同时离线编辑同一份病历可能覆盖较旧修改。API Key 仅在显式开启「包含 API Key」时写入远端同步文件或扫码同步码，请妥善保管远端存储与二维码。
- 标准病历 PDF（Windows 版）为“版式化图像 PDF”（每页 300 dpi 图像，保证中文打印效果一致），Android 版为矢量文本 PDF；PNG 长图为 300 DPI（Android 在内存不足时自动回退 200 DPI）；搜索/复制正文请使用纯文本复制或源数据。
- AI 使用统计/设备统计仅含调用次数、字符量、耗时与设备名称/平台，通过 `ai-usage.json` 同步；不含提问/回复正文或 API Key。自定义模块与自定义章节模板保存在本机（Android SharedPreferences / Windows `custom-modules.json`），不随 WebDAV/S3 同步或扫码同步码同步；跨设备请重新添加或复制同一模块配置。
- 未来 iOS / macOS 可复用 `shared/catalog/catalog.json`、`shared/legal/terms.json`、导入导出 JSON、同步文件格式与 AI/OCR/语音协议，原生实现 UI 与本地存储即可。
