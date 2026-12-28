# 数据格式与模板规范

## 1. 模板 catalog（`shared/catalog/catalog.json`）

顶层字段：

| 字段 | 说明 |
| --- | --- |
| `schemaVersion` | 当前为 `1` |
| `app` / `updatedAt` | 展示信息与模板库更新日期 |
| `patientFields` | 性别 `genders`（code/label）、年龄单位 `ageUnits`、婚姻状况、病史陈述者、可靠程度选项 |
| `hpiGuide` | 引导式现病史的 5 个输入项（key 固定为 `_guide.onset/main/associated/treatment/general`） |
| `aiPresets` | AI 服务商预设（id/name/baseUrl/model/note） |
| `templates[]` | 科室模板列表 |

`Template`：

| 字段 | 说明 |
| --- | --- |
| `id/name/shortName/department/accent/icon` | 标识与展示；`defaultGender` 仅妇产模板为 `female` |
| `description/suitableFor/aiFocus` | 说明、适用场景、注入 AI 的科室质控要点 |
| `chiefSuggestions/hpiSuggestions` | 主诉与现病史快捷短语示例；`hpiSuggestions` 中的数字占位使用 `{{num}}`（如 `患者于{{num}}天前无明显诱因出现`），两端显示为 `（数字）`，点击后依次弹出数字键盘收集数字并填入 |
| `checklist[]` | `{id, group, text, priority(high/normal), appliesTo?}` 问诊清单 |
| `redFlags[]` | `{id, keywords[], requires[]?, message}` 红旗规则：任一 keyword 被肯定提及且所有 requires 被肯定提及即命中 |
| `differentials[]` | 离线审核中展示的鉴别诊断思路；AI 模式会生成病例特异的鉴别 |
| `sections[]` | `{id, title, subtitle, normalPreset, fields[]}` |

`FieldDef`：

| 字段 | 说明 |
| --- | --- |
| `id` | **全局唯一**（在模板内），也是 AI patch 的目标 ID |
| `label/type` | 类型：`text` `textarea` `select` `multi` `number` `date` `computed` |
| `required` | 是否必填（进度/自动检查/评分依据） |
| `placeholder/hint/suggestions` | 输入提示、教学提示、快捷短语（text 替换；textarea 追加；当前值等于 normal 时替换） |
| `normal` | 正常体征文本，供「一键正常」使用（仅在 `normalPreset=true` 的章节提供该按钮） |
| `options` | select / multi 选项；multi 以全角分号 `；` 连接存储 |
| `rows/unit/appliesTo/warnLow/warnHigh/formula` | 多行行数、单位、`appliesTo=female`、数值参考范围、计算字段公式（`bmi`） |

新增模板的流程：在 `tools/catalog_templates_*.py` 中编写模板函数 → 运行 `python tools/build_catalog.py`（校验唯一 ID、字段类型、选项数量、预警关键字非空、12 个模板等）→ 两端 assets 自动更新 → 运行两端单元测试。

## 2. 病历记录 `CaseRecord`

```json
{
  "id": "uuid",
  "templateId": "cardiology",
  "templateName": "心血管内科",
  "patient": {
    "name": "张三", "gender": "female", "age": "58", "ageUnit": "year",
    "occupation": "退休", "ethnicity": "汉族", "maritalStatus": "已婚", "birthPlace": "江苏南京", "address": "…",
    "admissionDate": "2026-12-27", "recordDate": "2026-12-27",
    "source": "患者本人", "reliability": "可靠",
    "institution": "…", "ward": "…", "bedNo": "…", "recorder": "…"
  },
  "values": { "chief.complaint": "胸痛2小时", "hpi.story": "…", "_guide.onset": "…" },
  "checklist": { "cardio.pain_site": true },
  "status": "draft",
  "createdAt": "2026-12-27T08:39:00.000Z",
  "updatedAt": "2026-12-27T08:39:00.000Z"
}
```

- `patient.gender`: `male|female|other|""`；`ageUnit`: `year|month|day`。
- 时间戳为 UTC ISO-8601 毫秒字符串，按字符串排序即时间排序。
- `values` 中 `_guide.*` 仅本机保留，不计入进度/导出/AI 上下文；`computed` 字段不入库。
- 患者基本信息中姓名/性别/年龄计入必填完成度与本地检查；民族（`ethnicity`）、出生地、现住址、机构/病区/床号与记录者等身份字段仅用于本地导出，不发送给 AI。

## 3. 导入/导出文件

| 文件 | 结构 | 用途 |
| --- | --- | --- |
| 单病历 `.json` | `{"kind":"easycase.record","schemaVersion":1,"exportedAt":"…","record":{…}}` | 跨设备/跨端迁移单份病历 |
| 全量备份 `.json` | `{"kind":"easycase.backup","schemaVersion":1,"exportedAt":"…","records":[… ]}` | 备份全部病历 |
| 纯文本 | `RecordEngine.FormatText` 输出 | 复制/分享、粘贴到作业或文档 |

导入规则（两端一致）：接受 `easycase.record`、`easycase.backup`、仅含 `records` 的对象或裸 `CaseRecord`；按 `id` 合并，若已存在仅当导入记录 `updatedAt` 更新时覆盖；未知模板或空 ID 计入“无法识别”并跳过；最多 8 MB；失败不会修改现有数据。

## 4. 标准病历版式（PDF / PNG）

`MedicalDocumentBuilder.build(record, template, catalog)` 输出块列表，两端各自排版，**按国内《病历书写基本规范》入院记录版式**输出：

- `DocTitle`：「入 院 记 录」居中（宋体加粗、黑色），不再显示模板名，标题下方为黑色双横线（1.1 pt + 0.4 pt）。
- `DocInfoGrid` 顶部基本信息**两栏无框排版**（左栏 46% / 右栏 54%；不绘制中间竖线与底部横线，之后的主诉等正文全部单栏）：
  - 左栏（8 行）：`姓　　名`、`性　　别`、`年　　龄`、`民　　族`、`婚　　姻`、`出 生 地`、`职　　业`、`现 住 址`；
  - 右栏（8 行）：`入院日期`、`记录日期`（`YYYY-MM-DD` 自动转为 `YYYY年MM月D日`；未填显示 `____年__月__日`）、`病史陈述者`、`可靠程度`、`科室/病区`（实习医院/科室 + 病区）、`床　　号`、`记录者`、空行；
  - 未填写项显示 `—`；同一行左右栏自动按较高者换行对齐。
- 标准章节映射：
  - **行内加粗标题 + 内容**（`DocInline`，左对齐无缩进，格式为 `**标题：**内容`）：
    - `chief` → `主诉：`+ 内容；
    - `hpi` → `现病史：`+ 现病史；各科室 `*_focus` 专科问诊非空字段以 `字段名：值` 追加进同一段；
    - `past` → `既往史：`、`personal` → `个人史：`、`family`/`peds_family` → `家族史：`、`peds_birth`/`peds_feed`/`peds_growth` → `出生史 / 喂养史 / 生长发育及预防接种史：`、其他普通病史章节沿用其标题；多字段值以 `；` 连接并以 `。` 结尾；
    - `repro` → `婚育史：`；女性另起 `月经史：`（男性不输出月经史）；
    - `diagnosis` 的 `diag.primary` → **上方**行内块 `初步诊断：`（与 `诊断依据：` 左边缘平齐），`diag.basis` → `诊断依据：`、`diag.differential` → `鉴别诊断：`（必填为空显示「（未填写）」，选填为空省略）；
    - `plan` → `诊疗计划：`（多字段值以 `；` 连接）；
    - `custom.*` 自定义模块按模板中的顺序追加在「诊疗计划」之后、签名之前，格式 `**模块名：**内容`（单字段直接输出值，多字段输出 `字段名：值` 以 `；` 连接；模块留空且无必填字段时不输出；必填为空的模块输出「（未填写）」）；
    - **末尾再补一个 `DocRight`「初步诊断：」**：位于「诊疗计划」（如有自定义模块则在其后）之后、空行与签名之前，整体靠右（起始 x≈300 pt），与「医师签名」左边缘平齐，内容与上方初步诊断相同；
  - **居中章节标题**（`DocSection`，水平居中加粗）：`体格检查`、`专科情况`、`辅助检查`；
  - **`vitals`（体格检查内）**：`DocVitals` **4 栏无框分栏**，不绘制内外表格线；每格为行内「**加粗标签：**数值」格式（全角括号），如 `**体温（T）：**36.5℃`、`**脉搏（P）：**82次/分`、`**呼吸（R）：**18次/分`、`**血压（BP）：**128/78mmHg`、`**血氧饱和度（SpO₂）：**98%`、`**身高：**165cm`、`**体重：**60kg`、`**BMI：**22.0kg/m²`，以及模板中的 `头围` 等字段；未填写显示 `—`，末行不足 4 栏补空单元格；
  - `pe` 系统查体与 `*_exam` 专科查体：在对应居中标题下逐字段输出首行缩进 2 字符的 `**字段名：**内容` 行内加粗段落；`pe` 章节标题、字段名称/顺序/默认值/快捷短语可由用户按模板自定义（默认 14 项：一般情况、皮肤、黏膜、浅表淋巴结、头部（头颅、眼、耳、鼻、口腔）、颈部、胸廓、肺脏、心脏、腹部、腹部器官、肛门、直肠、外生殖器、脊柱、四肢、神经系统）；
  - `aux` 辅助检查：在居中「辅助检查」标题下输出内容（单字段直接段落，多字段逐项带字段标签）；
  - 签名栏：`DocSign` 整体位于页面右侧（起始 x≈300 pt），块内左对齐输出「医师签名：{记录者或下划线}」「日期：{记录日期或 ____年__月__日}」，两端保证两行不拆页、且章节标题不与正文分离；末尾「初步诊断」与「医师签名」左边缘一致。
- 分享前图片预览：Android 病历页右上角分享图标生成 144 DPI 预览 PNG 在对话框内滚动预览（可「分享图片」调起系统分享 300 DPI PNG、或进入导出/保存/复制），Windows「分享 / 导出」按钮生成 300 DPI PNG 在 ContentDialog 内预览并可保存 PNG、PDF 或进入更多导出。
- 段落排版：行内章节起始于左边距无缩进，换行顶格；查体/辅助检查段落首行缩进 2 字符、折行顶格；行首避头点（`，。、；：？！）】》」』”’` 不出现在新行行首）；空行保留；内容为空且必填时显示「（未填写）」，选填为空省略。
- 续页与页脚：第 1 页顶部为完整标题；第 2 页起顶部运行页眉「入 院 记 录」（左）+「姓名：…」（右）+ 细线；页脚仅居中「第 X 页 / 共 Y 页」，不再输出品牌/免责文字或页脚横线。
- 版式参数：A4（595.28×841.89 pt），左右边距 56 pt；Windows 宋体（SimSun/宋体，回退 Noto Serif CJK / 微软雅黑）正文 12 pt、行高 18.6 pt、居中章节标题 12.6 pt 加粗、标题 20 pt；Android `serif`（Noto Serif CJK）正文 10.8 pt、行高 18.4 pt、居中章节标题 12.4 pt 加粗、标题 20 pt；正文区域底部 786 pt。
- 输出：
  - Android PDF：`PdfDocument` 矢量文本；PNG：**300 DPI**（2480×3508 px/页，页间距 36 px 浅灰）纵向长图；内存不足时自动回退 200 DPI。
  - Windows PDF：每页 **300 DPI** 位图转 JPEG 95% 后封装为 PDF 1.4（MediaBox 595.28×841.89 pt，`/Filter /DCTDecode`，每页嵌入 `/Width 2480 /Height 3508` 图像）；PNG 同样为 300 DPI 纵向长图（逐页渲染以降低峰值内存）。

## 5. 用户使用条款（`shared/legal/terms.json`）

```json
{
  "version": "2026-12-27",
  "title": "易病历 EasyCase 用户使用条款与隐私说明",
  "updatedAt": "2026-12-27",
  "effectiveDate": "2026-12-27",
  "intro": "……",
  "notice": "特别提示：……",
  "sections": [{"heading": "一、条款的接受与适用范围", "paragraphs": ["1.1 ……"]}],
  "footer": "……"
}
```

- 共 19 节：条款接受与适用范围、服务说明、医疗与教学免责声明、用户责任与使用规范、患者信息与隐私保护、AI 功能与第三方模型服务、文字识别（OCR）功能、WebDAV / S3 同步与第三方存储、数据备份与丢失风险、更新/版本渠道与测试版、知识产权、第三方组件与外部服务、服务变更/中断与终止、免责声明、责任限制、未成年人使用、条款的修改、法律适用与争议解决、其他。
- `tools/build_catalog.py` 同时将 `docs/TERMS.md` 对应内容复制为 `android/app/src/main/assets/terms.json` 与 `windows/EasyCase/Assets/terms.json`。
- 两端记录用户已同意的 `version`：Android SharedPreferences `terms.acceptedVersion`；Windows `settings.json` 的 `termsAcceptedVersion`。版本号不一致时重新弹出条款门禁。

## 6. 引导式现病史与智能问诊的本地键

| 键 | 说明 |
| --- | --- |
| `_guide.onsetNum` | 病程数字（字符串，允许小数，最长 5 字符），合成时自动接单位与“前” |
| `_guide.onsetUnit` | 病程单位：`分钟/小时/天/周/月/年`，空视为 `天` |
| `_guide.onset` | 起病诱因与具体情况自由文本（兼容 0.1.0 旧数据，如“3天前受凉后”） |
| `_consult.log` | 智能问诊问答记录的 JSON 数组字符串：`[{"question":"…","answer":"…","topic":"…"}]` |
| `_consult.draft` | 兼容旧版的现病史草稿字段（新版本继续同步写入 `drafts["hpi.story"]` 的值，便于降级兼容） |
| `_consult.drafts`（0.3.9+） | 分章节 AI 问诊草稿对象 `ConsultDrafts`：`{"fields":{"hpi.story":"…","past.allergy":"…","cardio.symptoms":"…"}}`，键为模板目标字段 ID（现病史、专科问诊、既往史、个人史、婚育史/月经史、家族史等）；读取时若为空则从旧 `_consult.draft` 迁移为 `hpi.story`；写入病历时 `consultApplyDrafts` 按 `ConsultTargets.buildApplyUpdates` 一次性覆盖所有非空字段 |

- `composeHpi` 规则：`onset = (onsetNum 非空 ? onsetNum + (onsetUnit 或 天) + "前" : "") + (onset 原文非空 ? "，" + onset原文 : "")`，整体前加“患者”。
- 所有以 `_` 开头的键均不参与进度统计、红旗证据文本（`evidenceText` 过滤 `_` 前缀）、AI 病历上下文、文本导出与标准病历版式；仅随本地 `cases.json` 与备份/同步 `records.json` 一起保存。

## 7. 同步文件（WebDAV / S3）

远端目录（WebDAV `remoteDir` 或 S3 `prefix`，默认 `easycase-sync`）下四个文件：

- `records.json`：`BackupEnvelope`（`{"kind":"easycase.backup","schemaVersion":1,"exportedAt":"…","records":[…未删除病历…]}`）。合并规则：按 `id` 去重，`updatedAt` 字符串较新者保留；任一侧独有记录保留；已删除病历由 `deleted.json` 墓碑阻止重新出现（全部病历删除时可为空数组）。
- `deleted.json`（0.3.8+）：删除墓碑 `DeletedEnvelope`（`{"kind":"easycase.deleted","schemaVersion":1,"updatedAt":"…","deleted":[{"id":"…","deletedAt":"2026-12-28T12:00:00.000Z"}]}`）。合并规则：同 id 保留较新的 `deletedAt`；`deletedAt >= record.updatedAt` 时记录被删除（云端/本地副本均清理，墓碑保留防止再次下载）；`record.updatedAt > deletedAt` 时保留更新后的记录并清除墓碑。远端无 `deleted.json` 视为无墓碑。
- `ai-usage.json`（0.4.0+，开启 `syncAiUsage` 时读写）：AI 使用统计同步文件 `AiUsageSyncEnvelope`：
```json
{
  "kind": "easycase.ai-usage", "schemaVersion": 1, "updatedAt": "2026-12-28T12:00:00.000Z",
  "devices": [
    {
      "id": "本机随机设备ID", "name": "设备名称（如 DESKTOP-XXXX / Xiaomi 14）", "platform": "windows|android",
      "updatedAt": "2026-12-28T12:00:00.000Z",
      "totalCalls": 42, "successCalls": 38, "failedCalls": 4,
      "totalInputChars": 150000, "totalOutputChars": 74500, "totalDurationMs": 51200,
      "totalSuggestions": 27, "totalApplied": 19,
      "modeUsage": {"review": {"calls": 6, "success": 6, "failed": 0, "inputChars": 0, "outputChars": 0, "durationMs": 0, "suggestions": 12}},
      "templateUsage": {"内科通用": 19},
      "dailyCounts": {"2026-12-28": 12}
    }
  ]
}
```
  - 合并规则：`devices` 中每个 `id` 代表一台独立安装；**本机条目始终以本机统计为准**（不会被云端同 id 旧数据覆盖），其他设备条目取本机缓存与云端中 `updatedAt` 较新者；合并后如与云端不同则上传完整 `devices` 列表。本机 `AiUsageDoc.devices` 同时保存本机条目与其他设备快照，`AiUsage.summarize` 按全部设备聚合计算出总调用/字符/耗时/模式/模板/每日趋势与各设备占比。
  - 设备身份：首次启动生成随机 UUID（Android `SharedPreferences` `ai.deviceId`；Windows `%LOCALAPPDATA%\EasyCase\ai-device.id`），设备名称 Android 为 `Build.MANUFACTURER + Build.MODEL`、Windows 为 `Environment.MachineName`，平台为 `android`/`windows`；仅用于使用设备统计，不含硬件序列号，也不发送给 AI。
  - 隐私：文件仅含次数、字符量、耗时、建议采纳数与设备名称/平台，不含提问/回复正文、病历内容或任何 API Key。
- `settings.json`：`SyncSettingsDoc`：

```json
{
  "kind": "easycase.sync.settings",
  "schemaVersion": 1,
  "updatedAt": "2026-12-27T12:00:00.000Z",
  "settings": {
    "themeMode": "system", "themeColor": "teal",
    "aiPresetId": "deepseek", "aiBaseUrl": "https://api.deepseek.com/v1", "aiModel": "deepseek-chat", "aiTemperature": 0.2,
    "updateChannel": "stable", "autoCheckUpdate": true,
    "aiApiKey": "", "ocrApiKey": "", "voiceApiKey": "", "apiKeysIncluded": false
  }
}
```

- `apiKeysIncluded=true` 时接收端才会用非空的 `aiApiKey/ocrApiKey/voiceApiKey` 更新本机加密保存的 Key；只有发送端同步配置开启 `syncApiKeys` 时才会上传 Key，否则三个字段为空且 `apiKeysIncluded=false`。OCR/语音服务的服务商/Base URL/模型保存在本机设置（`ocr.*` / `voice.*`），不随 `settings.json` 同步，但会包含在电脑扫码同步码中。
- 测试连接：在远端目录写入 `.easycase-probe`，读回比对后删除（WebDAV 先 `MKCOL` 建目录）。

## 8. 扫码同步码（`ECASE1:`）

编码：`"ECASE1:" + Base64URL_NoPadding( gzip( UTF-8( JSON(QrPayload) ) ) )`；两端实现一致（Android `QrSync.kt` 与 Windows `QrSync.cs`，有交叉解码单元测试）。

```json
{
  "v": 1, "k": "easycase.settings", "t": "2026-12-27T12:00:00.000Z",
  "s": {
    "tm": "light", "tc": "blue",
    "ap": "deepseek", "au": "https://api.deepseek.com/v1", "am": "deepseek-chat", "at": 0.2,
    "uc": "stable", "ac": true,
    "op": "bailian-ocr", "ou": "https://dashscope.aliyuncs.com/compatible-mode/v1", "om": "qwen-vl-ocr-latest",
    "vp": "system", "vu": "https://api.siliconflow.cn/v1", "vm": "FunAudioLLM/SenseVoiceSmall",
    "sp": "webdav", "wu": "https://dav.example.com/dav", "wn": "user", "wd": "easycase-sync",
    "se": "s3.bitiful.net", "sr": "cn-east-1", "sb": "bucket", "sx": "easycase-sync", "sl": false,
    "rr": true, "rs": true, "ra": false, "sk": false,
    "ak": "sk-ai…", "ok": "sk-ocr…", "vk": "sk-voice…",
    "wp": "webdav-password", "ka": "S3 Access Key", "ks": "S3 Secret Key"
  }
}
```

| 字段 | 含义 |
| --- | --- |
| `v` / `k` | 协议版本（1）与类型 `easycase.settings` |
| `tm` / `tc` | 主题模式 `system/light/dark` / 主题色 id（`teal/blue/indigo/green/orange/rose/purple/system`） |
| `ap/au/am/at` | AI 服务商预设、Base URL、模型、temperature |
| `uc/ac` | 更新渠道 `stable/beta`、自动检查更新 |
| `op/ou/om` | 在线 OCR 预设、Base URL、模型 |
| `vp/vu/vm` | 语音输入预设（`system/siliconflow/custom`）、Base URL、模型 |
| `sp/wu/wn/wd` | 同步方式（`none/webdav/s3`）、WebDAV 地址、用户名、远程目录 |
| `se/sr/sb/sx/sl` | S3 端点、区域、Bucket、前缀、路径风格 |
| `rr/rs/ra/sk` | 同步病历、同步设置、启动自动同步、同步设置时包含 API Key |
| `ak/ok/vk` | AI / 在线 OCR / 语音 API Key（仅当电脑端勾选“包含 API Key 与同步密码/密钥”时写入；默认包含） |
| `wp/ka/ks` | WebDAV 密码、S3 Access Key、S3 Secret Key（同上） |

- 应用规则：空字符串/`null` 字段不改动本机对应设置；密钥存在时覆盖本机加密存储，不存在时保留本机已有值。
- 安全：电脑端二维码默认隐藏，点击「显示二维码」才生成，离开页面自动隐藏；`ECASE1:` 同步码同样包含所勾选的密钥，请勿公开分享。实测带完整凭证的同步码约 560–650 字符，二维码版本约 680×680 px（8 px/模块）。

## 9. 本机设置文件（Windows `%LOCALAPPDATA%\EasyCase`）

| 文件 | 内容 |
| --- | --- |
| `cases.json` | 全部病历 |
| `settings.json` | AI 非密钥设置、`theme`、`themeColor`、`updateChannel`、`autoCheckUpdate`、`syncSettingsUpdatedAt`、`termsAcceptedVersion`、`lastSyncAt`、`ocrPresetId/ocrBaseUrl/ocrModel`、`voicePresetId/voiceBaseUrl/voiceModel` |
| `secrets.dat` / `ocr-secret.dat` / `voice-secret.dat` | DPAPI 加密的 AI / OCR / 语音 API Key |
| `sync.json` / `sync-secrets.dat` | 同步配置（`provider`、WebDAV/S3 地址与开关、`syncApiKeys`）/ DPAPI 加密的 WebDAV 密码与 S3 AK/SK |
| `custom-modules.json` | 每模板自定义模块与章节模板覆盖：`{"<templateId>": [SectionDef, …]}`，其中 `custom.*` 为扩展模块、`override.<sectionId>` 为对应内置章节（如 `override.pe`、`override.past`、`override.cardio_focus`）的自定义模板，与内置 catalog 合并后作为有效模板使用 |
| `deleted-records.json` | 本机病历删除墓碑：`[{"id":"…","deletedAt":"…"}]`，同步时与云端 `deleted.json` 合并，防止已删除病历被重新下载 |
| `ai-usage.json` | 本机 AI 使用统计与同步快照 `AiUsageDoc`（本机总调用/成功/失败/输入输出字符/耗时/建议生成与应用数、`modeUsage`、`templateUsage`、`dailyCounts`，设备身份 `deviceId/deviceName/platform`，以及按设备保存的 `devices` 快照）；不含任何提问/回复正文或密钥 |
| `ai-device.id` | Windows 本机随机 AI 使用设备 ID（UUID 文本，首次启动生成；仅用于设备统计） |

Android 对应保存在 `SharedPreferences("easycase_settings")`，密钥由 Keystore AES-GCM 加密（别名 `easycase_ai_key_v1`、`easycase_sync_v1`、`easycase_ocr_key_v1`、`easycase_voice_key_v1`）；自定义模块/章节模板覆盖保存在 `catalog.customModules`（JSON：`{"<templateId>": [SectionDef, …]}`，与 Windows `custom-modules.json` 结构一致）；删除墓碑保存在 `sync.deletedRecords`（`List<DeletedRecord>` JSON），AI 使用统计保存在 `ai.usage`（`AiUsageDoc` JSON），Android 设备 ID 保存在 `ai.deviceId`（若旧版本已有 `ai.usage`，启动时自动迁移为本机设备快照）。

## 10. 自定义模块（模板扩展）

两端在模板页提供「自定义模块」管理：按模板添加、编辑、删除扩展模块，保存后立即合并到有效 catalog（不修改内置 `catalog.json` 文件），新建或打开该模板的病历即可填写，并进入进度统计、本地检查、AI 上下文与标准病历导出。

- 存储位置：Android `SharedPreferences("easycase_settings")` 的 `catalog.customModules`；Windows `%LOCALAPPDATA%\EasyCase\custom-modules.json`。均为设备本机数据，不随 `settings.json` 或扫码同步码同步。
- 模块 ID 统一为 `custom.<moduleKey>`（`moduleKey` 由时间戳生成，小写字母/数字/`_`/`-`，最长 24 字符）；字段 ID 为 `custom.<moduleKey>.f1`、`f2`……，保证与内置字段及跨病历数据不冲突。
- `SectionDef` 结构同内置章节（`id/title/subtitle/normalPreset=false/fields[]`）；字段类型支持 `text` `textarea` `number` `decimal` `select` `multi`，`select/multi` 必须提供至少一个选项，否则规范化为 `text`；空名称字段与空模块在保存时会被忽略。
- 内置快捷预设：案例摘要、学习收获、带教点评、空白模块；任一模块可自行增减字段、设置必填、填写提示、示例内容、单位与选项。
- 导出与 AI：字段值以普通 `values["custom.…"]` 保存，参与 `progress`、`localReview`、`evidenceText` 与 AI 上下文；导出的标准病历中，非空的自定义模块按保存顺序位于「诊疗计划」之后、医师签名之前。删除模块后，既往病历中遗留的 `custom.*` 键保留在 JSON 中，但不再显示或导出。

### 10.1 自定义章节模板（`override.<sectionId>`）

两端「科室模板 → 定制章节模板」可选择任意内置章节（主诉、现病史、专科问诊、既往史、个人史、婚育史/月经史、家族史、生命体征、体格检查、专科查体、辅助检查、诊断与依据、诊疗计划等），把用户修改后的章节以 `SectionDef` 形式保存在同一本机 map 中（Android `catalog.customModules` / Windows `custom-modules.json`），条目 ID 为 `override.<sectionId>`（旧版 `override.pe` 继续兼容），不写入内置 catalog 文件，不随同步/扫码迁移。结构：`{id:"override.past", title:"…", subtitle:"…", normalPreset:false, fields:[FieldDef…]}`。

- 字段 ID：保留原字段 ID（如 `pe.general`、`past.health`、`cardio.symptoms`）以便已有病历内容继续绑定；新增字段自动生成 `<sectionId>.custom.fN`（冲突时加 `xN` 后缀；PE 兼容 `pe.custom.fN`）。
- 可编辑属性：`label`（≤40 字）、`type`（`textarea/text/number/decimal/date/select/multi/computed`）、`required`、`normal`（一键正常/默认值，≤1000 字）、`suggestions`（快捷短语，≤30 条）、`hint`、`placeholder`、`unit`、`options`、`rows`；原有字段的 `appliesTo/warnLow/warnHigh` 以及 `computed` 字段的 `formula` 在字段 ID 未变时由 `normalizeOverride(sectionId, section, original)` 自动保留。
- 合并：`CustomModules.merge` 先规范化全部 `override.*`，再用覆盖替换模板中同 `sectionId` 的内置章节（模板中不存在的章节追加）；`custom.*` 模块仍追加在最后。标题/说明/字段顺序均按覆盖内容，导出、填写页、进度、质控与 AI 上下文读取合并后的有效模板。
- 恢复默认：删除该模板对应 `override.<sectionId>` 条目，重新合并内置章节；已有病历中遗留的旧/自定义字段值保留在 JSON 中但不再显示/导出，恢复默认字段后按原 ID 重新显示。


## 运行日志格式

日志为 UTF-8 纯文本，每行一条标准记录：

```
2026-12-28 19:32:30.516 +08:00 [INFO] [tid:2] [UserAction] action=record_create record=a1b2…z9y8 template=cardiology
2026-12-28 19:32:35.694 +08:00 [INFO] [tid:2] [Sync] sync success provider=webdav mergedRecords=4 appliedSettings=False costMs=390
2026-12-28 19:33:05.260 +08:00 [ERROR] [tid:2] [Update] check failed | System.Threading.Tasks.TaskCanceledException: ... | ...
```

- 级别：`DEBUG` / `INFO` / `WARN` / `ERROR`；标签包括 `App / Lifecycle / UserAction / Store / AI / Consult / OCR / Voice / Sync / Update / Export / Preview / Data / Crash / FileIo / AppLog` 等。
- 位置与轮转：Android `filesDir/logs/easycase-YYYYMMDD.log`；Windows `%LOCALAPPDATA%\EasyCase\logs\easycase-YYYYMMDD.log`；单文件 2 MB 切分，最多保留最新 7 个文件。
- 脱敏：写入前经过 `LogRedactor.sanitize`；`key=value` / JSON 字段 / 中文键中的密钥、Token、密码、手机号、身份证号、姓名、病历正文等替换为 `***`；手机号、身份证号、邮箱、URL 用户信息、敏感查询参数、Bearer/AWS/JWT/sk- 令牌做模式脱敏；单条日志按级别截断（2000 / 6000 字符）。
- 导出：Android 日志页导出至 `下载/EasyCase/easycase-log-时间戳.txt`；Windows 日志页通过另存为对话框导出 `easycase-log-时间戳.txt`。导出内容含设备信息头与最近日志，不包含任何密钥或病历正文。
