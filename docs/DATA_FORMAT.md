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
