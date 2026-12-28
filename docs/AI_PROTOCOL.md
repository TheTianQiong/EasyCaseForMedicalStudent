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

## 6. 综合 AI 智能问诊（`consult`）

- 入口条件：已配置 AI API Key 且已填写主诉（`chief.complaint`）。病历编辑页的「AI 智能问诊」入口位于**主诉与现病史之间**，点击进入独立问诊页面（Android `ConsultScreen` / Windows `ConsultPage`）；若主诉为空或未配置 Key 则在页面内提示。
- 采集范围：`ConsultTargets.targets(template, record)` 按模板顺序选取 `hpi`、专科问诊（`*_focus`）、`past`、`personal`、`repro`、`family` 及儿科病史（`peds_family`/`peds_birth`/`peds_feed`/`peds_growth`）字段，排除 `appliesTo="female"` 且患者为男性的字段，排除主诉/生命体征/体格检查/专科查体/辅助检查/诊断/计划；每个目标字段在 user 消息中列出字段 ID、标签、类型、可选项、字段提示、病历已有值与当前草稿。
- user 消息：`buildContext(template, record, catalog)`（已隐去身份） + `【主诉】…` + `【本次问诊采集范围与当前草稿】`（按章节分组的目标字段清单） + `【当前草稿（JSON…）】`（`_consult.drafts`） + `【问诊记录】`（`_consult.log`） + `【已问过的问题】` + 章节顺序要求与范围外提示。患者姓名、民族、地址、医院、床号、记录者不发送。
- system 提示要求：
  1. **一次只问一个问题**：`question` 最多一个问号，禁止“是否……以及……”“有没有……同时……”或一次抛出多个维度；`options` 只是同一问题的回答候选；
  2. **按章节覆盖全部采集范围**：顺序为 现病史 → 专科问诊 → 既往史 → 个人史 → 婚育史/月经史 → 家族史 → 儿科病史（如适用）；不得询问主诉、生命体征、查体、辅助检查、诊断/鉴别诊断/诊疗计划；一次回答明确多个字段时可同时写入多个字段；阴性回答也要写入（“否认/无”）；
  3. **避免重复并推进章节**：对照问诊记录、已问过的问题与当前草稿，已覆盖要素不得再问（含同义改写）；完成一个章节后进入下一个未覆盖章节；通常 10–20 问，最多 24 问；
  4. **选项两类**：`inputType="choice"` 可直接作为回答（`placeholder` 留空，点击即提交 label）；`inputType="text|number|decimal"` 需补充内容（必须给 `hint`/`placeholder`；数值给 `unit`）；“其他”必须给 `hint`；
  5. **每轮输出 `drafts` 对象**（键为字段 ID，值为该字段完整草稿，即使 `finished=false`）：只允许采集范围内的字段 ID；基于【当前草稿】增量更新，保留医学生手动修改的措辞；`hpi.story` 以“患者……”开头按现病史要素组织；`select/multi` 优先从可选项中选择（多个用“；”分隔）；不得编造或把问句当事实；`finished=true` 时给出已采集字段的完整定稿；
  6. 采集范围内所有章节核心信息已确认或已问 20–24 问后 `finished=true`、`options=[]`、`question` 简短结束语、`summary` 总结已覆盖/仍待核实及未采集项。
- 输出 JSON（每轮均带更新后的 `drafts`，保留 `draft` 仅作为旧版兼容/现病史摘要）：

```json
{
  "stage": "既往史 · 过敏史",
  "question": "这一个问题的完整表述（只含一个问号）",
  "options": [
    {"label": "受凉后", "hint": "受凉后起病", "placeholder": "", "inputType": "choice", "unit": ""},
    {"label": "持续时间", "hint": "填写症状已持续多久", "placeholder": "3", "inputType": "number", "unit": "天"},
    {"label": "过敏药物", "hint": "请描述过敏药物及反应", "placeholder": "如：青霉素过敏，皮疹", "inputType": "text", "unit": ""}
  ],
  "finished": false,
  "summary": "",
  "drafts": {"hpi.story": "现病史完整草稿", "past.allergy": "否认食物及药物过敏史"}
}
```

- 解析（`AiParser.parseConsult` / `AiParser.ParseConsult`）：剥离 ``` 围栏并截取首个 `{` 到最后一个 `}`；`finished` 接受布尔或 `"true"`；优先读取 `drafts` 对象（过滤空键/空值，每个值截断至 4000 字），若为空则回退读取旧 `draft` 作为 `drafts["hpi.story"]`，同时 `ConsultStep.draft = drafts["hpi.story"]`；`options` 兼容 `label/text/title`、`hint/description`、`placeholder/example`、`inputType/input`；`inputType` 归一化为 `choice`（choice/quick/direct/select/boolean/yesno 或含“直接/选择”）/`number`（number/int/integer/含“整数”）/`decimal`（decimal/float/double/含“小数”）/`textarea`/`text`；**兼容启发式**：若选项为未识别的 `text` 且 `hint` 与 `placeholder` 均为空，则视为可直接提交的 `choice`；去重并最多 8 个选项；非法 JSON 时返回 `plainText` 步骤，UI 提供“重试（要求返回选项）”。
- 本地质量兜底（`ConsultRules` / `ConsultTargets`，两端共享并由单元测试覆盖）：
  - `isCompoundQuestion`：问号数量 > 1 或疑问词（是否/有无/有没有/什么/多久/多少/怎样/哪里…）出现 ≥ 2 次即视为一次多问；
  - `questionTopic`：按关键词归类维度（现病史 onset/site/nature/severity/duration/frequency/radiation/modify/treatment/general/associated，以及 allergy/vaccination/infectious/surgery/family/menstrual/marital/smoking/alcohol/drugs/occupation/medication/past_disease）；
  - `isDuplicateQuestion`：去标点/虚词后比较签名（相同、包含且长度比 ≥ 60%）、二元组字符相似度 ≥ 60%，或属于同一维度即视为重复；
  - 首次命中重复或多问时自动携带【额外要求】重试一次；若重试后仍重复/多问：若 `NextFallbackQuestion`（9 个现病史 + 13 个既往史/个人史/婚育史/家族史维度）仍有未覆盖项则改用本地确定问题；否则再用 `ConsultTargets.nextFieldFallback` 按尚未有草稿的目标字段生成问题；均已覆盖或达到 `MAX_QUESTIONS=24` 时生成本地 `finished=true` 小结（`AutoFinishedSummary`）结束；
- 草稿与写入：
  - `ConsultTargets.normalizeValue(type, options, raw)` 对 `multi` 按 `；、,，\n` 拆分并匹配选项后按选项顺序用“；”连接，`select` 优先精确/包含匹配选项，未命中保留原文；
  - `mergeDrafts(requestBase, incoming, current)`：AI 返回的字段仅当该字段当前草稿仍等于请求前快照（用户未在请求期间手动修改）时采用，手动修改的字段始终保留；未知字段 ID 在写入前按目标字段过滤；
  - `buildApplyUpdates(targets, drafts)` 仅保留目标字段中的非空草稿并归一化；两端应用前列出“已有内容且与草稿不同”的冲突字段并二次确认，随后一次性写入全部非空字段（`hpi.story` 等直接覆盖），同时保存 `_consult.drafts` 与 `_consult.draft`；
  - 草稿持久化在 `_consult.drafts`（`ConsultDrafts`）；读取时兼容旧版 `_consult.draft` 迁移；「重新问诊」清空 `_consult.log`、`_consult.draft` 与 `_consult.drafts`；问诊记录可折叠查看。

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
