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

**绝不发送**：患者姓名、出生地、现住址、实习医院/科室/病区、床号、记录者；API Key 仅作为 Authorization 头。`_guide.*` 引导式输入不发送。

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
