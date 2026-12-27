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
| `chiefSuggestions/hpiSuggestions` | 主诉与现病史快捷短语示例 |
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
    "occupation": "退休", "maritalStatus": "已婚", "birthPlace": "江苏南京", "address": "…",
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
- 患者基本信息中姓名/性别/年龄计入必填完成度与本地检查；其余身份字段仅用于本地导出。

## 3. 导入/导出文件

| 文件 | 结构 | 用途 |
| --- | --- | --- |
| 单病历 `.json` | `{"kind":"easycase.record","schemaVersion":1,"exportedAt":"…","record":{…}}` | 跨设备/跨端迁移单份病历 |
| 全量备份 `.json` | `{"kind":"easycase.backup","schemaVersion":1,"exportedAt":"…","records":[… ]}` | 备份全部病历 |
| 纯文本 | `RecordEngine.FormatText` 输出 | 复制/分享、粘贴到作业或文档 |

导入规则（两端一致）：接受 `easycase.record`、`easycase.backup`、仅含 `records` 的对象或裸 `CaseRecord`；按 `id` 合并，若已存在仅当导入记录 `updatedAt` 更新时覆盖；未知模板或空 ID 计入“无法识别”并跳过；最多 8 MB；失败不会修改现有数据。

## 4. 标准病历版式（PDF / PNG）

`MedicalDocumentBuilder.build(record, template, catalog)` 输出块列表，两端各自排版：

- `DocTitle`：「入 院 记 录」+ 模板名，居中，主题色（模板 accent，默认 `#0F766E`）+ 双细线；
- `DocInfo`：姓名/性别/年龄/婚姻；职业/出生地；现住址；入院日期/记录日期/病史陈述者（可靠程度）；科室病区床号/记录者；信息块后细分隔线；
- 按模板顺序输出章节：
  - `vitals` → 「生命体征」+ T/P/R/BP/SpO₂ 一行 + 身高/体重/BMI/头围等一行；
  - 单字段章节（主诉、现病史、家族史、辅助检查）→ 章节标题 + 段落（首行缩进 2 字符）；
  - 多字段章节（专科问诊、既往史、个人史、体格检查、专科查体等）→ 每个显示字段一行「字段名：值」，必填为空显示「（未填写）」，选填为空省略；整节为空则省略；
  - 男性不输出月经史，婚育史章节标题自动变为「婚育史」；
- 空 18 pt 后输出「记录者签名：…」「日期：…」右对齐（两端均保证签名与日期不分页拆开）；
- 页眉/页脚：
  - 第 1 页顶部为完整标题；第 2 页起顶部运行页眉：「入 院 记 录 · 模板名」+「姓名：…」+ 细线；
  - 每页底部细线 + 「易病历 EasyCase 导出 · 仅供教学与病历书写训练」+「第 X 页 / 共 Y 页」。
- 版式参数：A4（595.28×841.89 pt），左右边距 54 pt，正文 10.5 pt、行高 16.9 pt，章节标题 12.5 pt 加粗主题色下划线，患者信息 10.2 pt；同时限制分页时正文区域底部 786 pt。
- 输出：
  - Android PDF：`PdfDocument` 矢量文本；PNG：2× 位图（1191×1684 px/页）纵向拼接。
  - Windows PDF：每页 144 dpi 位图转 JPEG 92% 后封装为 PDF 1.4（MediaBox 595.28×841.89 pt，`/Filter /DCTDecode`）；PNG 同样为 144 dpi 纵向长图。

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

- `composeHpi` 规则：`onset = (onsetNum 非空 ? onsetNum + (onsetUnit 或 天) + "前" : "") + (onset 原文非空 ? "，" + onset原文 : "")`，整体前加“患者”。
- 所有以 `_` 开头的键均不参与进度统计、红旗证据文本（`evidenceText` 过滤 `_` 前缀）、AI 病历上下文、文本导出与标准病历版式；仅随本地 `cases.json` 与备份/同步 `records.json` 一起保存。

## 7. 同步文件（WebDAV / S3）

远端目录（WebDAV `remoteDir` 或 S3 `prefix`，默认 `easycase-sync`）下两个文件：

- `records.json`：`BackupEnvelope`（`{"kind":"easycase.backup","schemaVersion":1,"exportedAt":"…","records":[…全部病历…]}`）。合并规则：按 `id` 去重，`updatedAt` 字符串较新者保留；任一侧独有记录保留；不执行远端删除。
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

Android 对应保存在 `SharedPreferences("easycase_settings")`，密钥由 Keystore AES-GCM 加密（别名 `easycase_ai_key_v1`、`easycase_sync_v1`、`easycase_ocr_key_v1`、`easycase_voice_key_v1`）。
