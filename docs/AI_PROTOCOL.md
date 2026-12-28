# AI 协议与提示词

两端实现一致：`AiClient`（OpenAI 兼容 `/chat/completions`，非流式）、`AiPrompts`（上下文与提示词）、`AiParser`（容错 JSON 解析）。

## 1. 接口配置

- 请求：`POST {BaseURL}/chat/completions`
  - Header：`Authorization: Bearer <API Key>`、`Content-Type: application/json`
  - Body：`{"model": "...", "temperature": 0.2, "stream": false, "messages": [{"role": "system|user|assistant", "content": "..."}]}`
- Base URL 归一化：自动补 `https://`、去尾部 `/`、若误填到 `/chat/completions` 则剥离；超时 200 秒。
- 预设（`catalog.aiPresets`）：DeepSeek（`https://api.deepseek.com/v1`，`deepseek-chat`）、通义千问（`https://dashscope.aliyuncs.com/compatible-mode/v1`，`qwen-plus`）、智谱 GLM（`https://open.bigmodel.cn/api/paas/v4`，`glm-4-flash`）、Kimi（`https://api.moonshot.cn/v1`，`moonshot-v1-8k`）、自定义。
- 测试连接：temperature=0，system「你是连接测试助手。」user「请只回复四个字：连接成功」。

## 2. 脱敏上下文（`buildContext`）

发送给模型的 user 消息由以下块组成：

```
【科室模板】名称（科室）
【模板质控要点】template.aiFocus
【患者信息（已隐去身份）】性别；年龄+单位；职业；婚姻
【已填写病历内容】
- 章节｜字段 [fieldId]：值（换行替换为 " / "，跳过 computed、不适用女性的字段与空值）
【未填写的必填项（文本类）】
- 章节｜字段 [fieldId]
【问诊清单情况】
已确认 x/y 项；未确认的重点条目：…
【可修改字段ID清单（fieldId 只能取自此表）】
- fieldId｜label｜section｜必填/选填｜type
【本地红旗规则命中（仅供参考，请独立判断）】
- …
```

**绝不发送**：患者姓名、民族、出生地、现住址、实习医院/科室/病区、床号、记录者；API Key 仅作为 Authorization 头。`_guide.*` 引导式输入不发送。

## 3. 模式与输出 JSON

所有模式都要求模型“只输出一个 JSON 对象，不要 Markdown 代码块，不要额外文字”；解析器仍会剥离 ``` 围栏并截取首个 `{` 到最后一个 `}`。

### 3.1 审核 `review`

输出：

```json
{
  "score": 0,
  "summary": "总体评价（2-4 句）",
  "issues": [{"severity": "critical|warning|info", "fieldId": "字段ID或空字符串", "title": "简短标题", "message": "具体问题与依据", "suggestion": "修改建议"}],
  "redFlags": ["需要立即关注的临床警示"],
  "differentials": ["疾病名——支持点/不支持点/待排检查"],
  "questions": ["建议下一步追问或核对的问题"],
  "patches": []
}
```

- 评分参考（50/25/15/10）：必填完整性、病史质量与逻辑、专科查体与辅助检查针对性、诊断/鉴别/计划合理性。
- 约束：不编造；不替代上级决策；issues ≤ 12 条且聚焦质量/逻辑/临床思维，不逐个罗列空字段；differentials 必须结合病例；patch 固定为空。
- 解析：`fieldId` 不在模板字段表或为 computed 时置空；`severity` 映射 critical（crit/error/high/严重/危急）、info（info/low/提示），其余 warning；按严重程度排序；issues ≤ 16，redFlags/differentials/questions 各 ≤ 10。
- 若模型未返回可解析 JSON：返回 `summary=原文（≤4000 字）` 的报告，并在 UI 隐藏无意义的 0 分。

### 3.2 补全 `complete`

- 候选：文本类（非 computed/number/date）空必填字段，附字段 ID、示例、可选值、常用表述；附 `surveyNote` 禁止默认把未记录内容当成“否认”。
- 规则：只可基于已有病历合理推断；不得编造事实；无法推断时用「【待核实】」开头的规范草稿/追问占位；每条 value 是字段完整新文本；不符合患者情况的字段不生成；≤ 12 条，优先必填。
- 输出结构同上（`score=0`），`patches` 元素：`{"fieldId","value","reason","confidence":"high|medium|low"}`。

### 3.3 润色 `polish`

- 候选：已填写的 text/textarea 字段及字数。
- 规则：严格保留全部事实（症状、体征、时间、数值、剂量、阴阳性结论、诊断）；仅优化术语、句式、逻辑顺序与客观性；矛盾/缺漏写入 questions；只输出确有修改的字段，value 为完整新文本；≤ 12 条。

### 3.4 拍照整理 `ocr`

- 输入：用户校对后的 OCR 文本（来源：Android ML Kit / Windows OCR）。
- 规则：整理并映射到模板对应字段（可同时输出多个字段 patch）；只使用 OCR 文字与已填病历中的事实，绝不编造检查数值/既往史/过敏史/用药/家族史/时间；OCR 明显错字可结合上下文纠正并在 reason 注明；必填缺项用「【待核实】」占位；≤ 16 条；含糊内容写进 questions。
- 输出结构与补全相同；UI 标题显示「AI 拍照整理建议」。

### 3.5 病历问答 `chat`

- system：角色（AI 临床带教助手）+ 4 条要求（仅基于病历、简洁分点、危急先按规范处置、不声称已修改病历）+ 脱敏上下文。
- 历史：保留最近 12 条，且从 user 消息开始；超时/错误时把失败原因作为 assistant 气泡显示，不破坏已有对话。

## 4. 解析器与补丁应用

- 补丁只在 `mode != review` 时解析；`fieldId` 必须存在于当前模板且不是 computed；value 为空或重复 fieldId 跳过；最多 20 条。
- 每条补丁补充 `sectionTitle`、`label`（来自模板）。
- 应用：单条“应用此建议”或“全部应用”（全部应用需二次确认）；应用后只修改对应字段并刷新进度/自动检查，AI 结果标记为“过期”（提示重新审核），已应用的补丁从列表移除。
- 所有 AI 生成内容显示“需核对后使用”的提示；来源标记为 `source=ai`，与本地规则报告（`source=local`）可切换查看。

## 5. 兼容与容错

- `differentials` 同时兼容字符串数组与 `{name,support,against}` 对象数组；`fieldId` 兼容 `fieldId`/`field`；`value` 兼容 `value`/`newValue`；`suggestion` 兼容 `suggestion`/`advice`。
- 解析器不依赖特定供应商的 `response_format`；若所选模型 JSON 稳定性差，建议降低 temperature（0.1–0.2）或更换模型。

## 6. 现病史智能问诊（`consult`）

- 入口条件：已配置 AI API Key 且已填写主诉（`chief.complaint`）。在病历编辑页点击「AI 智能问诊」进入**独立问诊页面**（Android `ConsultScreen` / Windows `ConsultPage`）；若主诉为空或未配置 Key 则在页面内提示。
- 上下文：`buildContext(template, record, catalog)`（已隐去身份） + `【主诉】…` + `【当前现病史草稿】`（`record.values["_consult.draft"]`，医学生可手动修改） + `【问诊记录】`（每条形如 `1. 问题：<question>\n   回答：<answer>`，来自 `record.values["_consult.log"]`） + `【已问过的问题】` + 非现病史范围提示。患者姓名、民族、地址、医院、床号、记录者不发送。
- system 提示要求：
  1. **一次只问一个现病史问题**：`question` 最多一个问号，禁止“是否……以及……”“有没有……同时……”或一次抛出多个症状/维度；`options` 只是同一问题的回答候选；
  2. **严格限定现病史**：仅起病时间与诱因、主要症状特点、伴随症状、本次发病后诊治经过、发病以来一般情况；严禁询问或写入既往史（疾病/手术外伤/输血/传染病/过敏/预防接种/长期用药）、个人史、婚育史/月经史、家族史、体格检查、辅助检查、诊断、鉴别诊断、诊疗计划；回答夹带非现病史信息至多在 `summary` 提醒归入其他章节；
  3. **避免重复**：对照问诊记录、已问过的问题与草稿，已覆盖要素不得再次询问（含同义改写），每个要素只问一次；“无/否认”后转入下一要素；通常 5–8 个有效问题覆盖主要要素；
  4. **选项两类**：`inputType="choice"` 可直接作为回答（`placeholder` 留空，点击即提交 label）；`inputType="text|number|decimal"` 需补充内容（必须给 `hint`/`placeholder`；数值给 `unit`）；“其他”必须给 `hint`；
  5. **每轮都输出 `draft`**（即使 `finished=false`）：在【当前现病史草稿】基础上增量更新，尽量保留医学生手动修改的措辞；只写现病史范围内已确认事实，以“患者……”开头，按起病→主要症状→伴随→本次诊治经过→一般情况组织；不得编造，不得写入既往史等非现病史内容；未核实项可标 `【待核实】`；
  6. 要素基本覆盖或已问 5–8 个有效问题后 `finished=true`、`options=[]`、`question` 简短结束语、`summary` 总结已覆盖/仍待核实及建议在其他章节补充的内容（不写入草稿）。
- 输出 JSON（每轮均带更新后的 `draft`）：

```json
{
  "stage": "起病与诱因",
  "question": "这一个问题的完整表述（只含一个问号）",
  "options": [
    {"label": "受凉后", "hint": "受凉后起病", "placeholder": "", "inputType": "choice", "unit": ""},
    {"label": "持续时间", "hint": "填写症状已持续多久", "placeholder": "3", "inputType": "number", "unit": "天"},
    {"label": "疼痛性质", "hint": "描述疼痛的性质", "placeholder": "压榨样、刺痛、胀痛等", "inputType": "text", "unit": ""}
  ],
  "finished": false,
  "summary": "",
  "draft": "基于当前草稿更新后的现病史草稿（每轮都要输出，仅限现病史）"
}
```

- 解析（`AiParser.parseConsult` / `AiParser.ParseConsult`）：剥离 ``` 围栏并截取首个 `{` 到最后一个 `}`；`finished` 接受布尔或 `"true"`；读取每轮 `draft`；`options` 兼容 `label/text/title`、`hint/description`、`placeholder/example`、`inputType/input`；`inputType` 归一化为 `choice`（choice/quick/direct/select/boolean/yesno 或含“直接/选择”）/`number`（number/int/integer/含“整数”）/`decimal`（decimal/float/double/含“小数”）/`textarea`/`text`；**兼容启发式**：若选项为未识别的 `text` 且 `hint` 与 `placeholder` 均为空，则视为可直接提交的 `choice`；去重并最多 8 个；非法 JSON 时返回 `plainText` 步骤，UI 提供“重试（要求返回选项）”。
- 本地质量兜底（`ConsultRules`，Android `ConsultRules` / Windows `ConsultRules`，有单元测试）：
  - `isCompoundQuestion`：问号数量 > 1 或疑问词（是否/有无/有没有/什么/多久/多少/怎样/哪里…）出现 ≥ 2 次即视为一次多问；
  - `questionTopic`：按关键词将问题归入现病史维度（诱因 onset / 部位 site / 性质 nature / 程度 severity / 持续时间 duration / 频率 frequency / 放射 radiation / 加重缓解 modify / 本次诊治 treatment / 一般情况 general / 伴随 associated）；
  - `isDuplicateQuestion`：去标点/常见虚词后比较问题签名（相同、包含且长度比 ≥ 60%）、二元组字符相似度 ≥ 60%，或**属于同一现病史维度**，均视为重复；
  - 首次命中重复或多问时自动携带【额外要求】重试一次；若重试后仍重复/多问：
    - 已问 ≥ 4 题或所有内置维度均已覆盖 → 本地生成 `finished=true` 小结（`AutoFinishedSummary`，保留草稿），不再提问；
    - 已问 < 4 题 → 由 `NextFallbackQuestion` 从内置 9 个现病史维度问题（诱因/部位/性质/程度/持续时间/加重缓解/伴随/本次诊治经过/一般情况）中选择尚未覆盖的一个题目与选项继续；
  - 问诊记录达到 `MAX_QUESTIONS=8` 时强制结束，避免无限重复循环。
- 交互与草稿：
  - `choice` 选项带「直接下一步」标记，单击即把 `{"question": 当前问题, "answer": option.label}` 追加到 `_consult.log` 并请求下一步；
  - 其余选项点击后出现填写区（数值型数字键盘并过滤字符、自动追加单位）→「提交并继续」提交回答并再次请求；
  - 独立页面在右侧（Windows）/下方（Android）提供**可编辑现病史草稿**：每轮 AI 返回非空 `draft` 且请求期间用户未手动改动时自动替换并保存到 `_consult.draft`；若用户在请求期间修改草稿则保留用户版本不覆盖；下一轮把当前草稿（含手动修改）作为基础传给模型；
  - 草稿可手动编辑或语音补充，随时点击「写入现病史并返回病历」写入 `hpi.story`（已有不同内容时二次确认）；「重新问诊」清空 `_consult.log` 与 `_consult.draft` 并重新开始；问诊记录可折叠查看。

## 7. 在线 OCR（手写识别）

- 预设（`OcrPresets` / `OcrPresets.All`）：

| id | 名称 | Base URL | 模型 |
| --- | --- | --- | --- |
| `bailian-ocr` | 阿里云百炼 · Qwen-VL-OCR | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-vl-ocr-latest` |
| `bailian-vl` | 阿里云百炼 · Qwen-VL 通用 | 同上 | `qwen-vl-max-latest` |
| `deepseek-ocr` | DeepSeek-OCR（第三方/自建） | 用户填写 | `deepseek-ocr` |
| `custom` | 自定义视觉 OCR | 用户填写 | 用户填写 |

- 请求：`POST {BaseURL}/chat/completions`，`Authorization: Bearer <OCR API Key>`，`temperature: 0`，`stream: false`，`messages`：
  - `system`：医学文档 OCR 助手，逐行输出纯文本、保留术语/数字/单位/阴阳性、不总结不翻译、无法辨认用“□”；
  - `user` content 数组：`[{"type":"text","text":"请识别并输出这张图片中的全部文字，只返回识别出的文字。"},{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,…"}}]`。
- 图片处理：Android 端按需下采样并缩放至最长边 1600 px、JPEG 85；Windows 端 `System.Drawing` 等比缩放至最长边 1600 px、JPEG 85。
- 响应：取 `choices[0].message.content`，兼容字符串或 `[{type:"text",text:"…"}]` 数组；去除 Markdown 代码围栏。错误时给出 HTTP 状态与 `error.message` 摘要。
- 离线 OCR 与在线 OCR 可随时在拍照识病历面板切换；在线失败后 Windows 端询问是否改用离线 OCR 重试。

## 8. 语音输入（语音转文字）

- 预设（`VoicePresets` / `VoicePresets.All`）：

| id | 名称 | Base URL | 模型 | 说明 |
| --- | --- | --- | --- | --- |
| `system` | 系统语音识别 | — | — | Android：`RecognizerIntent.ACTION_RECOGNIZE_SPEECH`（zh-CN）；Windows：`Windows.Media.SpeechRecognition.SpeechRecognizer`（zh-* 语言包） |
| `siliconflow` | 硅基流动 · SenseVoice | `https://api.siliconflow.cn/v1` | `FunAudioLLM/SenseVoiceSmall` | 在线转写 |
| `custom` | 自定义语音转写 | 用户填写 | 用户填写 | 任意 OpenAI 兼容服务 |

- 在线请求：`POST {BaseURL}/audio/transcriptions`，`Authorization: Bearer <Voice API Key>`，`multipart/form-data` 字段：`file`（Android 为 AAC/M4A `voice.m4a`，`audio/mp4`；Windows 为 16 kHz/16-bit 单声道 PCM WAV `voice.wav`，`audio/wav`）、`model`、`language=zh`、`response_format=json`。响应读取 `text`（兼容 `choices[0].message.content` 或纯文本），去首尾引号。
- 追加规则（`appendDictation` / `Dictation.Append`）：结果去除首尾空白；若当前字段为空直接写入；若当前值以 `。；，、！？,.;!?：:` 或空白结尾则直接拼接，否则先补中文逗号“，”再拼接。
- 系统语音：不录音上传，不消耗在线额度；Windows 若未安装中文语音识别语言包会提示改用在线转写。
- 密钥与配置：OCR/语音的 Base URL/模型保存在本机设置（不参与 `settings.json` 同步），API Key 分别加密存储（Android Keystore / Windows DPAPI），但会随“扫码同步设置”的二维码在电脑端勾选“包含 API Key”时一并传递。
