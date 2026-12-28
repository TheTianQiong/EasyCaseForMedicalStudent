package app.easycase.core

import app.easycase.data.AiPatch
import app.easycase.data.AiReport
import app.easycase.data.AppJson
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.ChatTurn
import app.easycase.data.FieldDef
import app.easycase.data.ReviewIssue
import app.easycase.data.Template
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Prompt builders shared (by spec) with the Windows client.
 * Privacy: patient name, address, institution, bed number and recorder are NEVER sent to the model.
 */
object AiPrompts {
    const val MODE_REVIEW = "review"
    const val MODE_COMPLETE = "complete"
    const val MODE_POLISH = "polish"
    const val MODE_OCR = "ocr"
    const val MODE_CONSULT = "consult"

    private fun line(label: String, value: String): String = "- $label：$value"

    fun buildContext(template: Template, record: CaseRecord, catalog: Catalog): String {
        val p = record.patient
        val gender = catalog.patientFields.genders.firstOrNull { it.code == p.gender }?.label ?: "未填"
        val unit = catalog.patientFields.ageUnits.firstOrNull { it.code == p.ageUnit }?.label ?: ""
        val sb = StringBuilder()
        sb.appendLine("【科室模板】${template.name}（${template.department}）")
        sb.appendLine("【模板质控要点】${template.aiFocus}")
        sb.appendLine("【患者信息（已隐去身份）】性别：$gender；年龄：${p.age.ifBlank { "未填" }}$unit；职业：${p.occupation.ifBlank { "未填" }}；婚姻：${p.maritalStatus.ifBlank { "未填" }}")

        sb.appendLine("【已填写病历内容】")
        var filled = 0
        for (section in template.sections) {
            for (field in section.fields) {
                if (field.type == "computed" || !RecordEngine.isApplicable(field, p)) continue
                val value = record.values[field.id]?.trim().orEmpty()
                if (value.isEmpty()) continue
                filled++
                sb.appendLine(line("${section.title}｜${field.label} [${field.id}]", value.replace("\n", " / ")))
            }
        }
        if (filled == 0) sb.appendLine("（暂无已填写内容）")

        val missing = mutableListOf<String>()
        for (section in template.sections) {
            for (field in section.fields) {
                if (field.type == "computed" || field.type == "number" || field.type == "date") continue
                if (!field.required || !RecordEngine.isApplicable(field, p)) continue
                if (record.values[field.id].isNullOrBlank()) missing.add("${section.title}｜${field.label} [${field.id}]")
            }
        }
        sb.appendLine("【未填写的必填项（文本类）】")
        if (missing.isEmpty()) sb.appendLine("（无）") else missing.forEach { sb.appendLine("- $it") }

        sb.appendLine("【问诊清单情况】")
        val applicable = template.checklist.filter { RecordEngine.isItemApplicable(it, p) }
        val done = applicable.count { record.checklist[it.id] == true }
        val uncheckedHigh = applicable.filter { it.priority == "high" && record.checklist[it.id] != true }
        sb.appendLine("已确认 $done/${applicable.size} 项；未确认的重点条目：${uncheckedHigh.joinToString("；") { it.text }.ifEmpty { "无" }}")

        sb.appendLine("【可修改字段ID清单（fieldId 只能取自此表）】")
        for (section in template.sections) {
            for (field in section.fields) {
                if (field.type == "computed") continue
                sb.appendLine("- ${field.id}｜${field.label}｜${section.title}｜${if (field.required) "必填" else "选填"}｜${field.type}")
            }
        }

        val localFlags = RecordEngine.matchRedFlags(record, template)
        if (localFlags.isNotEmpty()) {
            sb.appendLine("【本地红旗规则命中（仅供参考，请独立判断）】")
            localFlags.forEach { sb.appendLine("- $it") }
        }
        return sb.toString().trimEnd()
    }

    private fun surveyNote(): String =
        "注：以上清单中的既往疾病、过敏史、用药、家族史等“否认/无”类条目，若病历中没有明确记录，不得默认推断为“否认”；如需补全，请使用【待核实】提示。"

    fun reviewMessages(template: Template, record: CaseRecord, catalog: Catalog): List<ChatTurn> {
        val system = """
你是“易病历”临床病历质控与教学助手，服务对象是医学生和规培医生。请依据给定科室模板审核这份病历，帮助发现缺漏、逻辑问题和临床风险，并给出可执行的改进建议。
必须遵守：
1. 仅基于提供的病历内容进行评价，不编造患者信息、检查结果或既往史。
2. 不替代上级医师的诊疗决策；发现危及生命的警示信号时，明确建议立即按临床规范处理。
3. 使用规范、简洁的中文医学术语，语气像认真负责的带教老师。
4. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
{"score": 0, "summary": "总体评价（2-4 句）", "issues": [{"severity": "critical|warning|info", "fieldId": "字段ID或空字符串", "title": "简短标题", "message": "具体问题与依据", "suggestion": "修改建议"}], "redFlags": ["需要立即关注的临床警示"], "differentials": ["结合本病例的鉴别诊断思路：疾病名——支持点/不支持点/待排检查"], "questions": ["建议下一步追问或核对的问题"], "patches": []}
5. 评分（0-100）参考：必填项完整性 50%，病史内在质量与逻辑 25%，专科查体与辅助检查的针对性 15%，诊断、鉴别诊断与诊疗计划的合理性 10%。存在重大缺漏、逻辑矛盾或明显错误时应降低评分。
6. issues 按严重程度排序，最多 12 条，尽量具体到字段；fieldId 必须来自【可修改字段ID清单】，无法对应时填空字符串。不要逐个罗列所有空白字段（本地检查已提示），请聚焦内容质量、逻辑一致性和临床思维。
7. redFlags 只列真正需要警惕的临床风险，没有则给空数组；differentials 必须结合本病例已有信息，不要只罗列病名；questions 面向医学生下一步应追问或核对的问题，最多 8 条。
8. patches 固定为空数组 []。
            """.trim()
        val user = buildContext(template, record, catalog) + "\n\n请审核以上病历，并按要求输出 JSON。"
        return listOf(ChatTurn("system", system), ChatTurn("user", user))
    }

    fun completeMessages(template: Template, record: CaseRecord, catalog: Catalog): List<ChatTurn> {
        val p = record.patient
        val candidates = mutableListOf<String>()
        for (section in template.sections) {
            for (field in section.fields) {
                if (field.type == "computed" || field.type == "number" || field.type == "date") continue
                if (!field.required || !RecordEngine.isApplicable(field, p)) continue
                if (record.values[field.id].isNullOrBlank()) {
                    val opts = if (field.options.isNotEmpty()) "；可选值：${field.options.joinToString(" / ")}" else ""
                    val sug = if (field.suggestions.isNotEmpty()) "；常用表述：${field.suggestions.take(3).joinToString(" / ")}" else ""
                    candidates.add("- ${field.id}｜${section.title}｜${field.label}${if (field.placeholder.isNotBlank()) "；示例：${field.placeholder}" else ""}$opts$sug")
                }
            }
        }
        val system = """
你是“易病历”临床病历完善助手，帮助医学生把病历草稿补充完整。请针对【待补全字段】给出可以直接粘贴的完整草稿。
必须遵守：
1. 只能依据已有病历内容进行合理推断；严禁编造具体的检查数值、既往疾病、过敏史、用药、家族史、发病时间等事实性信息。
2. 若某字段无法从已有信息推断，请给出以“【待核实】”开头的规范化草稿或追问式占位（例如“【待核实】有无高血压、糖尿病病史及用药情况”），而不是下断言。
3. 保留已有信息的原意，使用规范的中文医学术语，符合该字段的书写要求；value 必须是该字段完整的新文本，而不是只写新增部分。
4. 不符合患者情况的字段（例如男性患者的月经史、与本次就诊无关的专科内容）不要生成补全。
5. 最多 12 条 patches，优先补全必填项；没有把握的字段降低 confidence。
6. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
{"score": 0, "summary": "补全思路说明（2-3 句）", "issues": [], "redFlags": [], "differentials": [], "questions": ["仍需向患者或上级医师核实的问题"], "patches": [{"fieldId": "字段ID", "value": "完整的新文本", "reason": "依据或为何需要核实", "confidence": "high|medium|low"}]}
            """.trim()
        val user = buildString {
            append(buildContext(template, record, catalog))
            appendLine()
            appendLine()
            appendLine("【待补全字段】")
            if (candidates.isEmpty()) appendLine("（无：文本类必填项均已填写。请仅返回 summary 说明无需补全，patches 为空数组。）")
            else candidates.forEach { appendLine(it) }
            appendLine(surveyNote())
            append("请按要求输出 JSON。")
        }
        return listOf(ChatTurn("system", system), ChatTurn("user", user))
    }

    fun polishMessages(template: Template, record: CaseRecord, catalog: Catalog): List<ChatTurn> {
        val p = record.patient
        val candidates = mutableListOf<String>()
        for (section in template.sections) {
            for (field in section.fields) {
                if (field.id.startsWith("_guide.") || (field.type != "text" && field.type != "textarea")) continue
                if (!RecordEngine.isApplicable(field, p)) continue
                val value = record.values[field.id]?.trim().orEmpty()
                if (value.isNotEmpty()) candidates.add("- ${field.id}｜${section.title}｜${field.label}｜当前字数 ${value.length}")
            }
        }
        val system = """
你是“易病历”临床病历润色助手，帮助医学生把已填写的病历内容修改得更规范、精炼、条理清晰。
必须遵守：
1. 严格保留原文的全部事实信息：不得新增或删除症状、体征、时间、数值、剂量、阴阳性结论和诊断；不得改变原意。
2. 仅优化医学术语、句式、逻辑顺序、条理和客观性（例如把口语改为规范书面语、按时间顺序重组现病史、使诊断依据分条更清晰）。
3. 原文存在矛盾、缺漏或可疑之处时，不要臆测修改，把它写进 questions 供核实。
4. 只对确实需要修改的字段输出 patch；不需要修改的字段不要输出。value 必须是修改后的完整文本。
5. 最多 12 条 patches。只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
{"score": 0, "summary": "润色说明（2-3 句）", "issues": [], "redFlags": [], "differentials": [], "questions": ["需要核实的问题"], "patches": [{"fieldId": "字段ID", "value": "润色后的完整文本", "reason": "修改说明", "confidence": "high|medium|low"}]}
        """.trim()
        val user = buildString {
            append(buildContext(template, record, catalog))
            appendLine()
            appendLine()
            appendLine("【可润色字段（已填写）】")
            if (candidates.isEmpty()) appendLine("（无：暂无可润色的文本内容。）")
            else candidates.forEach { appendLine(it) }
            append("请按要求输出 JSON。")
        }
        return listOf(ChatTurn("system", system), ChatTurn("user", user))
    }

    fun ocrMessages(template: Template, record: CaseRecord, catalog: Catalog, ocrText: String): List<ChatTurn> {
        val system = """
你是“易病历”病历整理助手。用户通过拍照识别（OCR）得到了一段纸质病历、问诊记录或查体笔记的文字，其中可能存在错别字、识别错误、顺序混乱、口语化表达和缺漏信息。
请把这段文字准确整理并映射到当前病历模板的对应字段，同时在不编造事实的前提下帮助完善病历。
必须遵守：
1. 只使用【OCR 识别文字】中明确出现的事实，以及【已填写病历内容】中的已有信息；严禁编造 OCR 中没有的检查数值、既往史、过敏史、用药、家族史、时间等事实。
2. 对 OCR 明显识别错误的医学术语可结合上下文纠正，并在 reason 中注明“已按上下文纠正 OCR 错字”。
3. OCR 未提供、但该字段为必填或重要缺项时，可用“【待核实】”开头的规范化追问或占位草稿补全，不得下断言。
4. 如果 OCR 文字同时涉及多个字段（例如主诉、现病史、既往史、查体、诊断），请分别输出对应的 patch；每个 value 是该字段完整的新文本。
5. 不符合患者情况的字段（如男性患者的月经史、无关专科内容）不要生成。
6. 最多 16 条 patches；OCR 中无法归属或含糊的内容写进 questions 供人工核对。
7. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
{"score": 0, "summary": "整理思路说明（2-3 句）", "issues": [], "redFlags": [], "differentials": [], "questions": ["需要人工核对的问题"], "patches": [{"fieldId": "字段ID", "value": "完整的新文本", "reason": "来自 OCR 的哪段内容或补全依据", "confidence": "high|medium|low"}]}
        """.trim()
        val user = buildString {
            append(buildContext(template, record, catalog))
            appendLine()
            appendLine()
            appendLine("【OCR 识别文字（经用户初步校对）】")
            appendLine(ocrText.trim())
            appendLine()
            append("请按要求输出 JSON。")
        }
        return listOf(ChatTurn("system", system), ChatTurn("user", user))
    }

    /**
     * 智能问诊：given the chief complaint and the Q&A log so far, ask the model for the next
     * consultation direction as clickable options; when enough has been covered it returns a draft.
     */
    fun consultMessages(
        template: Template,
        record: CaseRecord,
        catalog: Catalog,
        log: List<app.easycase.data.ConsultEntry>,
        drafts: Map<String, String> = emptyMap(),
        retryHint: String = "",
    ): List<ChatTurn> {
        val system = """
你是“易病历”临床问诊带教助手，正在协助医学生围绕主诉完成一次系统问诊，并实时维护按病历字段组织的多章节草稿。
必须严格遵守：
1. 一次只问一个问题（一问一答）：每轮的 question 只能包含一个疑问句，最多出现一个问号“？”；禁止“是否……以及……”“有没有……同时……”或一次抛出两个及以上症状/维度；只能追问当前最关键的一个缺失要素。options 只是这同一个问题的回答候选，不是新的问题。
2. 采集范围：只采集【本次问诊采集范围与当前草稿】列出的章节与字段，按以下顺序推进并全部覆盖：现病史 → 专科问诊 → 既往史 → 个人史 → 婚育史/月经史 → 家族史 → 儿科病史（如适用）。不得询问主诉、生命体征、体格检查/专科查体、辅助检查、诊断、鉴别诊断或诊疗计划；这些不在采集范围内。若回答中夹带范围外信息，只在 summary 提醒，不写入草稿。
3. 避免重复询问并推进章节：先对照【问诊记录】、【已问过的问题】和【当前草稿】，已问过或已明确覆盖的要素不得再次提问（包括同义改写）；每个字段至少确认一次。回答为“无/否认”时也要把阴性结果写入对应字段并转入下一个未覆盖字段。若一次回答已同时明确多个字段（如“平素体健，否认高血压糖尿病，无手术过敏史”），可一次写入多个对应字段，不必逐项重复追问。优先覆盖现病史核心要素，再覆盖专科问诊要点、既往史、个人史、婚育史/月经史、家族史与儿科病史；完成一个章节后应进入下一个未覆盖章节，不要停留在同一章节反复提问。通常 10–20 个有效问题即可覆盖，最多不超过 24 个问题。
4. 选项 label 要简短（2–10 个字），分两类：① 可直接作为回答、无需再输入（如“受凉后”“情绪激动后”“无明显诱因”“是”“否”“无”“否认”等），inputType 设为 "choice"，hint 可简短说明，placeholder 留空，点击后直接提交该选项并进入下一问；② 需要医学生补充描述（如“疼痛性质”“放射部位”“本次诊治经过”“用药情况”“其他”等），inputType 设为 "text"，必须给 hint 与 placeholder；需要填写数值（持续时间、次数、剂量、体温等）时 inputType 为 "number" 或 "decimal" 并在 unit 给出单位（如“天”“℃”“分”）。每个问题尽量同时包含 choice 选项与需要补充的 text/number 选项；"其他" 必须给 hint。
5. 每轮都必须更新并输出 drafts（对象，键为字段 ID，值为该字段完整草稿），即使尚未 finished：
   - 只允许使用【本次问诊采集范围与当前草稿】中的字段 ID 作为键；只写已经由患者回答确认的事实，严禁编造或把问句当作事实；
   - 在【当前草稿】基础上增量更新；若医学生已手动修改某字段草稿，必须保留其措辞，只补充/修正新获得的事实；尚未问到的字段可以省略或保留原值；
   - hpi.story 以“患者……”开头，按起病时间与诱因→主要症状特点→伴随症状→本次诊治经过→发病以来一般情况组织成完整段落；
   - 其他字段按对应字段含义简洁规范书写；select/multi 字段优先从对应“可选项”中选择（多个用“；”分隔）；确实不适用时留空或省略，不要写不存在的症状；
   - 病历已有内容仅作参考，只有患者本次回答确认或补充后才写入/更新草稿；finished=true 时给出所有已采集字段的完整定稿草稿。
6. 当采集范围内所有章节的核心信息已确认，或已问 20–24 个问题：finished 设为 true，options 为空数组，question 为简短结束语，summary 总结已覆盖的章节/字段、仍需核实之处与未采集项（不要写进草稿）。
7. 绝不编造患者回答；不替代上级医师决策；涉及危急征象时在 question 或 summary 中提醒立即按临床规范处置。
8. 只输出一个 JSON 对象，不要 Markdown 代码块，不要输出 JSON 以外的文字。结构如下：
{"stage": "既往史 · 过敏史", "question": "这一个问题的完整表述（只含一个问号）", "options": [{"label": "受凉后", "hint": "受凉后起病", "placeholder": "", "inputType": "choice", "unit": ""}, {"label": "持续时间", "hint": "填写症状已持续多久", "placeholder": "3", "inputType": "number", "unit": "天"}, {"label": "过敏药物", "hint": "请描述过敏药物及反应", "placeholder": "如：青霉素过敏，皮疹", "inputType": "text", "unit": ""}], "finished": false, "summary": "阶段小结（可选）", "drafts": {"hpi.story": "现病史完整草稿", "past.allergy": "否认食物及药物过敏史"}}
        """.trim()
        val targets = ConsultTargets.targets(template, record)
        val targetText = buildString {
            var lastSection = ""
            for (t in targets) {
                if (t.sectionId != lastSection) {
                    lastSection = t.sectionId
                    appendLine("▍${t.sectionTitle}（${ConsultTargets.kindLabel(t.sectionId)}，sectionId=${t.sectionId}）")
                }
                val existing = record.values[t.fieldId]?.trim().orEmpty()
                val current = drafts[t.fieldId]?.trim().orEmpty()
                append("  - ${t.fieldId}「${t.label}」[${t.type}]")
                if (t.options.isNotEmpty()) append(" 可选项：${t.options.joinToString("、")}")
                appendLine()
                if (t.hint.isNotBlank()) appendLine("      字段提示：${t.hint.replace("\n", " ").take(160)}")
                if (existing.isNotEmpty()) appendLine("      病历已有：${existing.replace("\n", " ").take(260)}")
                appendLine("      当前草稿：${current.replace("\n", " ").take(320).ifEmpty { "（暂无）" }}")
            }
        }.ifBlank { "（当前模板没有可采集的病史/专科问诊字段）" }
        val draftJson = AppJson.encodeToString(app.easycase.data.ConsultDrafts.serializer(), app.easycase.data.ConsultDrafts(drafts.filterValues { it.isNotBlank() }))
        val logText = if (log.isEmpty()) "（尚无问诊记录）" else log.mapIndexed { i, e ->
            "${i + 1}. 问题：${e.question.replace("\n", " ")}\n   回答：${e.answer.replace("\n", " ")}"
        }.joinToString("\n")
        val askedText = if (log.isEmpty()) "（尚未提问）" else log.mapIndexed { i, e ->
            "${i + 1}. ${e.question.replace("\n", " ")}"
        }.joinToString("\n")
        val user = buildString {
            append(buildContext(template, record, catalog))
            appendLine()
            appendLine()
            appendLine("【主诉】${record.values["chief.complaint"]?.trim().orEmpty().ifEmpty { "（未填写）" }}")
            appendLine("【本次问诊采集范围与当前草稿（必须按顺序覆盖全部章节，只允许写入这些字段ID）】")
            appendLine(targetText)
            appendLine("【当前草稿（JSON，医学生可手动修改；请在此基础上增量更新并尽量保留其措辞）】")
            appendLine(draftJson)
            appendLine("【问诊记录】")
            appendLine(logText)
            appendLine("【已问过的问题（禁止重复或同义改写再次询问）】")
            appendLine(askedText)
            appendLine("【顺序要求】请按 现病史 → 专科问诊 → 既往史 → 个人史 → 婚育史/月经史 → 家族史 → 儿科病史 的顺序推进；每一轮只问一个最关键的问题，完成一个章节后进入下一个尚未覆盖的章节，最终覆盖采集范围内的所有章节。")
            appendLine("【注意】主诉、生命体征、体格检查/专科查体、辅助检查、诊断、鉴别诊断与诊疗计划不属于问诊采集范围，即使未填写也不要询问，也不要写入 drafts。")
            if (retryHint.isNotBlank()) {
                appendLine("【额外要求】$retryHint")
            }
            appendLine()
            append("请按要求只提出一个尚未问过的单一问题，并同时输出更新后的 drafts；若采集范围内各章节核心信息已较全面则输出 finished=true 与完整定稿 drafts。只输出 JSON。")
        }
        return listOf(ChatTurn("system", system), ChatTurn("user", user))
    }

    fun chatMessages(template: Template, record: CaseRecord, catalog: Catalog, history: List<ChatTurn>): List<ChatTurn> {
        val system = """
你是“易病历”AI 临床带教助手，正在协助医学生分析当前这份病历。
要求：
1. 仅基于提供的病历内容和通用医学知识回答，不编造患者信息；信息不足时明确说明需要补充什么。
2. 回答简洁、分点、可操作，使用规范中文医学术语，像带教老师一样解释“为什么”。
3. 不替代上级医师决策；涉及危急情况时，先提示立即按临床规范处置。
4. 如果用户要求修改病历，请说明可以在「审核/补全/润色」中一键生成修改建议；不要声称你已经修改了病历。

【当前病历上下文】
${buildContext(template, record, catalog)}
        """.trim()
        val turns = mutableListOf(ChatTurn("system", system))
        // keep the latest 12 turns, starting from a user turn
        val recent = history.takeLast(12).dropWhile { it.role != "user" }
        turns.addAll(recent)
        return turns
    }
}

/** Persists the guided consultation Q&A inside `record.values["_consult.log"]` (never exported or sent as a field). */
object ConsultLog {
    const val KEY = "_consult.log"
    const val DRAFT_KEY = "_consult.draft"
    const val DRAFTS_KEY = "_consult.drafts"

    fun parse(raw: String?): List<app.easycase.data.ConsultEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            AppJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(app.easycase.data.ConsultEntry.serializer()),
                raw,
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun encode(entries: List<app.easycase.data.ConsultEntry>): String =
        AppJson.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(app.easycase.data.ConsultEntry.serializer()),
            entries,
        )

    fun parseDrafts(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val doc = AppJson.decodeFromString(app.easycase.data.ConsultDrafts.serializer(), raw)
            doc.fields.filterKeys { it.isNotBlank() }.filterValues { it.isNotBlank() }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun encodeDrafts(fields: Map<String, String>): String =
        AppJson.encodeToString(
            app.easycase.data.ConsultDrafts.serializer(),
            app.easycase.data.ConsultDrafts(fields.filterKeys { it.isNotBlank() }.filterValues { it.isNotBlank() }),
        )

    /** Loads structured drafts, migrating the legacy single HPI draft (`_consult.draft`) when needed. */
    fun loadDrafts(storedDraftsRaw: String?, legacyDraftRaw: String?): Map<String, String> {
        val parsed = parseDrafts(storedDraftsRaw)
        if (parsed.isNotEmpty()) return parsed
        val legacy = legacyDraftRaw?.trim().orEmpty()
        return if (legacy.isNotEmpty()) mapOf("hpi.story" to legacy) else emptyMap()
    }
}

/** One editable draft target in the multi-section consultation (history / specialist inquiry fields only). */
data class ConsultTarget(
    val sectionId: String,
    val sectionTitle: String,
    val fieldId: String,
    val label: String,
    val type: String,
    val options: List<String>,
    val hint: String,
    val placeholder: String,
)

/**
 * Selects the fields covered by one comprehensive AI consultation: 现病史、专科问诊(*_focus)、
 * 既往史、个人史、婚育史/月经史、家族史及儿科病史等，不包含主诉/查体/辅助检查/诊断/计划。
 */
object ConsultTargets {
    private val EXTRA_HISTORY_SECTIONS = setOf("peds_family", "peds_birth", "peds_feed", "peds_growth")

    fun isTargetSection(sectionId: String): Boolean {
        val id = sectionId.trim()
        return id == "hpi" || id == "past" || id == "personal" || id == "repro" || id == "family" ||
            id.endsWith("_focus") || id in EXTRA_HISTORY_SECTIONS
    }

    fun kindLabel(sectionId: String): String = when {
        sectionId == "hpi" -> "现病史"
        sectionId == "past" -> "既往史"
        sectionId == "personal" -> "个人史"
        sectionId == "repro" -> "婚育史与月经史"
        sectionId == "family" || sectionId == "peds_family" -> "家族史"
        sectionId.endsWith("_focus") -> "专科问诊"
        else -> "儿科病史"
    }

    fun appliesTo(field: app.easycase.data.FieldDef, patient: app.easycase.data.PatientInfo): Boolean {
        val only = field.appliesTo?.trim().orEmpty()
        if (only.isEmpty()) return true
        if (only.equals("female", ignoreCase = true) && patient.gender.equals("male", ignoreCase = true)) return false
        return true
    }

    fun targets(template: Template, record: CaseRecord): List<ConsultTarget> {
        val out = mutableListOf<ConsultTarget>()
        for (section in template.sections) {
            if (!isTargetSection(section.id)) continue
            for (field in section.fields) {
                if (field.id.isBlank() || field.type == "computed") continue
                if (!appliesTo(field, record.patient)) continue
                out.add(
                    ConsultTarget(
                        sectionId = section.id,
                        sectionTitle = section.title.ifBlank { kindLabel(section.id) },
                        fieldId = field.id,
                        label = field.label.ifBlank { field.id },
                        type = field.type,
                        options = field.options,
                        hint = field.hint,
                        placeholder = field.placeholder,
                    )
                )
            }
        }
        return out
    }

    /** Normalizes select/multi values against the field's options; unknown free text is kept for select fields. */
    fun normalizeValue(type: String, options: List<String>, raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        val t = type.lowercase()
        if (t != "multi" && t != "select") return text
        if (options.isEmpty()) return text
        fun match(part: String): String? {
            val p = part.trim()
            if (p.isEmpty()) return null
            options.firstOrNull { it == p }?.let { return it }
            options.firstOrNull { it.contains(p, ignoreCase = true) || (p.length >= 2 && p.contains(it, ignoreCase = true)) }?.let { return it }
            return null
        }
        if (t == "select") {
            val exact = options.firstOrNull { it == text }
            if (exact != null) return exact
            // A select answer may be an option fragment or embed the option label inside a longer sentence.
            return options.firstOrNull { text.contains(it, ignoreCase = true) }
                ?: options.firstOrNull { it.contains(text, ignoreCase = true) }
                ?: text
        }
        val parts = text.split('；', ';', '、', ',', '，', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        val matched = parts.mapNotNull { match(it) }.toSet()
        if (matched.isEmpty()) return text
        return options.filter { it in matched }.joinToString("；").ifEmpty { text }
    }

    /** Builds the record updates from drafts, keeping only valid target fields with non-blank values. */
    fun buildApplyUpdates(targets: List<ConsultTarget>, drafts: Map<String, String>): Map<String, String> {
        val updates = linkedMapOf<String, String>()
        for (t in targets) {
            val raw = drafts[t.fieldId]?.trim().orEmpty()
            if (raw.isEmpty()) continue
            val value = normalizeValue(t.type, t.options, raw).take(4000).trim()
            if (value.isNotEmpty()) updates[t.fieldId] = value
        }
        return updates
    }

    /**
     * Merges AI-updated drafts with local manual edits: a field is replaced by AI only when the user
     * did not manually change it since the request was sent.
     */
    fun mergeDrafts(requestBase: Map<String, String>, incoming: Map<String, String>, current: Map<String, String>): Map<String, String> {
        val merged = current.toMutableMap()
        for ((k, v) in incoming) {
            if (k.isBlank() || v.isBlank()) continue
            if ((current[k] ?: "") == (requestBase[k] ?: "")) merged[k] = v.trim().take(4000)
        }
        return merged.filterKeys { it.isNotBlank() }.filterValues { it.isNotBlank() }
    }

    /** Deterministic fallback when the model keeps repeating and static fallback questions are exhausted. */
    fun nextFieldFallback(targets: List<ConsultTarget>, drafts: Map<String, String>, asked: List<String>): ConsultRules.FallbackQuestion? {
        for (t in targets) {
            if (!drafts[t.fieldId].isNullOrBlank()) continue
            val stage = "${ConsultTargets.kindLabel(t.sectionId)} · ${t.label}"
            val question = if (t.type == "select" || t.type == "multi") {
                "关于「${t.label}」，目前情况如何？"
            } else {
                "请补充「${t.label}」的具体情况？"
            }
            if (ConsultRules.isDuplicateQuestion(question, asked)) continue
            val options = mutableListOf<app.easycase.data.ConsultOption>()
            val yesNo = t.fieldId.startsWith("past.") || t.sectionId == "family" || t.sectionId == "peds_family"
            if (yesNo) {
                options.add(app.easycase.data.ConsultOption(label = "否认/无", hint = "明确否认或无症状", placeholder = "", inputType = "choice", unit = ""))
            }
            val choices = if (t.options.isNotEmpty()) t.options.take(6) else emptyList()
            for (o in choices) {
                options.add(app.easycase.data.ConsultOption(label = o.take(24), hint = "选择：$o", placeholder = "", inputType = "choice", unit = ""))
            }
            options.add(app.easycase.data.ConsultOption(label = "具体描述", hint = t.hint.ifBlank { "补充${t.label}的具体情况" }, placeholder = t.placeholder.ifBlank { "请填写实际情况" }, inputType = "text", unit = ""))
            return ConsultRules.FallbackQuestion(stage = stage, question = question, options = options.take(8))
        }
        return null
    }
}

/** Pure heuristics for keeping AI consultation to one non-repeated HPI question at a time. */
object ConsultRules {
    const val MAX_QUESTIONS = 24
    const val MIN_FORCE_FINISH_AFTER = 12

    private val INTERROGATIVES = listOf(
        "为什么", "为何", "多久", "多长时间", "几天", "多少", "什么", "怎样", "怎么", "如何",
        "哪些", "哪个", "哪里", "哪儿", "是否", "有没有", "有无", "能否", "可否", "吗",
    )
    private val FILLER = listOf("请问", "患者", "目前", "具体", "一下", "情况", "现在", "那么", "呢", "吗", "的")

    data class FallbackQuestion(
        val stage: String,
        val question: String,
        val options: List<app.easycase.data.ConsultOption>,
    )

    fun questionSignature(question: String): String {
        var s = question.lowercase().filter { it.isLetterOrDigit() }
        for (f in FILLER) s = s.replace(f, "")
        return s
    }

    private fun hasAny(q: String, vararg words: String): Boolean = words.any { q.contains(it) }

    /** Classifies a question into one HPI dimension so paraphrased repeats are still detected. */
    fun questionTopic(question: String): String {
        val q = (question ?: "").trim()
        if (q.isEmpty()) return ""
        return when {
            hasAny(q, "过敏") -> "allergy"
            hasAny(q, "预防接种", "疫苗", "接种") -> "vaccination"
            hasAny(q, "传染病", "肝炎", "结核", "艾滋", "梅毒", "疟疾") -> "infectious"
            hasAny(q, "手术", "外伤", "输血") -> "surgery"
            hasAny(q, "家族", "遗传") -> "family"
            hasAny(q, "月经", "初潮", "经期", "经量", "绝经", "LMP") -> "menstrual"
            hasAny(q, "婚育", "婚姻", "生育", "妊娠", "孕产", "分娩") -> "marital"
            hasAny(q, "吸烟", "抽烟", "烟龄", "吸烟史") -> "smoking"
            hasAny(q, "饮酒", "喝酒", "酗酒", "饮酒史") -> "alcohol"
            hasAny(q, "毒品", "吸毒", "嗜好") -> "drugs"
            hasAny(q, "职业", "工作环境", "居住", "毒物", "放射性", "接触史") -> "occupation"
            hasAny(q, "长期服", "长期用药", "目前用药", "正在服") -> "medication"
            hasAny(q, "既往", "慢性病", "基础疾病", "患病史") -> "past_disease"
            hasAny(q, "加重", "缓解") -> "modify"
            hasAny(q, "诱因", "起病", "出现", "发作", "诱发", "起病情况") -> "onset"
            hasAny(q, "部位", "哪里", "哪儿", "位置") -> "site"
            hasAny(q, "性质", "特点", "什么样", "怎样的") -> "nature"
            hasAny(q, "程度", "严重", "评分", "剧烈", "多痛") -> "severity"
            hasAny(q, "持续", "多久", "多长时间", "几天", "多少天", "几小时", "几分钟", "时长") -> "duration"
            hasAny(q, "频率", "次数", "多久一次", "反复", "经常") -> "frequency"
            hasAny(q, "放射", "牵涉", "肩背", "后背") -> "radiation"
            hasAny(q, "就诊", "医院", "诊治", "治疗", "用药", "服药", "效果") -> "treatment"
            hasAny(q, "精神", "食欲", "饮食", "睡眠", "大小便", "体重", "一般情况") -> "general"
            hasAny(q, "伴随", "伴有", "同时", "合并") -> "associated"
            else -> ""
        }
    }

    fun isCompoundQuestion(question: String): Boolean {
        val q = question.trim()
        if (q.isEmpty()) return false
        val marks = q.count { it == '？' || it == '?' }
        if (marks > 1) return true
        var hits = 0
        var index = 0
        while (index < q.length) {
            var matched = false
            for (word in INTERROGATIVES) {
                if (q.startsWith(word, index)) {
                    hits++
                    index += word.length
                    matched = true
                    break
                }
            }
            if (!matched) index++
        }
        return hits >= 2
    }

    private fun bigrams(s: String): Set<String> {
        if (s.length < 2) return if (s.isEmpty()) emptySet() else setOf(s)
        val set = mutableSetOf<String>()
        for (i in 0 until s.length - 1) set.add(s.substring(i, i + 2))
        return set
    }

    private fun similarByBigrams(a: String, b: String): Boolean {
        if (a.length < 4 || b.length < 4) return false
        val ga = bigrams(a)
        val gb = bigrams(b)
        if (ga.isEmpty() || gb.isEmpty()) return false
        val inter = ga.count { it in gb }
        val union = ga.size + gb.size - inter
        return union > 0 && inter * 10 >= union * 6
    }

    fun isDuplicateQuestion(question: String, asked: List<String>): Boolean {
        val sig = questionSignature(question)
        if (sig.length < 4) return false
        val topic = questionTopic(question)
        for (old in asked) {
            val other = questionSignature(old)
            if (other.length < 4 && old.isBlank()) continue
            if (sig == other) return true
            val otherTopic = questionTopic(old)
            if (topic.isNotEmpty() && topic == otherTopic) return true
            if (other.length >= 4) {
                val shorter = if (sig.length <= other.length) sig else other
                val longer = if (sig.length <= other.length) other else sig
                if (shorter.length >= 6 && longer.contains(shorter) && shorter.length * 10 >= longer.length * 6) return true
                if (similarByBigrams(sig, other)) return true
            }
        }
        return false
    }

    fun needsRetry(question: String, asked: List<String>): Boolean =
        isCompoundQuestion(question) || isDuplicateQuestion(question, asked)

    private fun choice(label: String, hint: String) = app.easycase.data.ConsultOption(
        label = label, hint = hint, placeholder = "", inputType = "choice", unit = "",
    )

    private fun freeText(label: String, hint: String, placeholder: String) = app.easycase.data.ConsultOption(
        label = label, hint = hint, placeholder = placeholder, inputType = "text", unit = "",
    )

    private val FALLBACK_QUESTIONS = listOf(
        FallbackQuestion(
            "起病与诱因", "本次症状是在什么情况下出现的？",
            listOf(
                choice("无明显诱因", "无明确诱因"),
                choice("受凉后", "受凉后出现"),
                choice("劳累后", "体力活动或劳累后出现"),
                choice("情绪激动后", "情绪波动后出现"),
                freeText("其他情况", "描述起病情况", "如：饱餐后、静息时"),
            ),
        ),
        FallbackQuestion(
            "主要症状部位", "症状主要位于什么部位？",
            listOf(freeText("描述部位", "填写具体部位", "如：胸骨后、心前区、上腹部")),
        ),
        FallbackQuestion(
            "主要症状性质", "症状的性质是怎样的？",
            listOf(freeText("描述性质", "填写性质特点", "如：压榨样、闷痛、刺痛、胀痛")),
        ),
        FallbackQuestion(
            "主要症状程度", "症状的严重程度如何？",
            listOf(
                choice("轻度", "可忍受，不影响日常活动"),
                choice("中度", "影响日常活动"),
                choice("重度", "难以忍受"),
                freeText("具体描述", "补充程度描述", "如：NRS 7 分"),
            ),
        ),
        FallbackQuestion(
            "主要症状持续时间", "症状每次或目前已持续多长时间？",
            listOf(
                choice("少于30分钟", "持续时间较短"),
                choice("30分钟至1小时", "持续约半小时至1小时"),
                choice("1至3小时", "持续数小时"),
                choice("超过3小时", "持续时间较长"),
                freeText("具体时长", "填写具体时间", "如：2小时，或 3天"),
            ),
        ),
        FallbackQuestion(
            "加重与缓解因素", "哪些因素会加重或缓解症状？",
            listOf(freeText("加重/缓解因素", "填写诱因与缓解方式", "如：活动后加重，休息或含服硝酸甘油后缓解")),
        ),
        FallbackQuestion(
            "伴随症状", "除主要症状外，是否伴有其他不适？",
            listOf(
                choice("无明显伴随症状", "无其他伴随不适"),
                choice("伴发热", "伴有发热"),
                choice("伴恶心呕吐", "伴恶心、呕吐"),
                choice("伴大汗", "伴大汗"),
                freeText("其他伴随症状", "补充其他伴随症状", "如：胸闷、气促、头晕"),
            ),
        ),
        FallbackQuestion(
            "本次诊治经过", "本次发病后是否就诊或自行用药？效果如何？",
            listOf(
                choice("未就诊未用药", "未就诊、未自行用药"),
                freeText("已就诊/用药", "填写就诊、检查及用药情况", "如：曾含服硝酸甘油1片，未就诊"),
            ),
        ),
        FallbackQuestion(
            "发病以来一般情况", "发病以来精神、食欲、睡眠、大小便及体重有无变化？",
            listOf(
                choice("一般情况尚可", "精神、食欲、睡眠、大小便均正常，体重无明显变化"),
                freeText("一般情况欠佳", "具体描述变化", "如：精神差，食欲下降，睡眠差"),
            ),
        ),
        FallbackQuestion(
            "既往史 · 一般健康与疾病史", "平素健康状况如何，是否患有高血压、糖尿病等慢性疾病？",
            listOf(
                choice("平素体健", "平素体健，否认慢性疾病"),
                choice("高血压", "有高血压病史"),
                choice("糖尿病", "有糖尿病史"),
                freeText("其他疾病", "填写具体疾病及控制情况", "如：冠心病3年，规律服药"),
            ),
        ),
        FallbackQuestion(
            "既往史 · 传染病史", "既往有无肝炎、结核等传染病史？",
            listOf(
                choice("否认传染病史", "否认肝炎、结核等传染病史"),
                choice("乙肝", "乙型病毒性肝炎史"),
                choice("结核", "结核病史"),
                freeText("其他传染病", "填写具体传染病及治疗情况", "如：结核已治愈"),
            ),
        ),
        FallbackQuestion(
            "既往史 · 手术外伤输血史", "既往有无手术、外伤或输血史？",
            listOf(
                choice("均否认", "否认手术、外伤及输血史"),
                freeText("手术/外伤/输血", "填写时间、原因及经过", "如：2018年阑尾切除术，无输血"),
            ),
        ),
        FallbackQuestion(
            "既往史 · 过敏史", "有无食物或药物过敏史？",
            listOf(
                choice("否认过敏史", "否认食物及药物过敏史"),
                choice("青霉素过敏", "青霉素类药物过敏"),
                choice("头孢过敏", "头孢类药物过敏"),
                freeText("其他过敏", "填写过敏原及过敏表现", "如：磺胺类药物过敏，皮疹"),
            ),
        ),
        FallbackQuestion(
            "既往史 · 预防接种史", "预防接种情况如何？",
            listOf(
                choice("按期接种", "预防接种按期进行"),
                choice("未接种/不详", "预防接种情况不详"),
                freeText("具体说明", "填写接种情况", "如：乙肝疫苗已全程接种"),
            ),
        ),
        FallbackQuestion(
            "既往史 · 目前用药", "目前是否长期服用药物？",
            listOf(
                choice("无长期用药", "目前未长期服用药物"),
                freeText("用药情况", "填写药物名称、剂量及疗程", "如：氨氯地平5mg每日1次"),
            ),
        ),
        FallbackQuestion(
            "个人史 · 吸烟史", "吸烟情况如何？",
            listOf(
                choice("不吸烟", "否认吸烟史"),
                choice("已戒烟", "既往吸烟，现已戒烟"),
                freeText("吸烟量", "填写每日支数及烟龄", "如：每日20支，20年"),
            ),
        ),
        FallbackQuestion(
            "个人史 · 饮酒史", "饮酒情况如何？",
            listOf(
                choice("不饮酒", "否认饮酒史"),
                choice("已戒酒", "既往饮酒，现已戒酒"),
                freeText("饮酒量", "填写种类、每日量及年限", "如：白酒每日100ml，10年"),
            ),
        ),
        FallbackQuestion(
            "个人史 · 职业与接触史", "职业、居住环境及毒物/放射性物质接触情况如何？",
            listOf(
                choice("无特殊接触", "居住及工作环境良好，无疫区、毒物及放射性物质接触"),
                freeText("具体说明", "填写职业、居住地及接触史", "如：农民，居住农村，无特殊接触"),
            ),
        ),
        FallbackQuestion(
            "个人史 · 特殊嗜好", "有无毒品或特殊嗜好史？",
            listOf(
                choice("均否认", "否认毒品及特殊嗜好史"),
                freeText("具体说明", "填写具体情况", ""),
            ),
        ),
        FallbackQuestion(
            "婚育史 · 婚姻与生育", "婚姻及生育情况如何？",
            listOf(
                choice("未婚未育", "未婚未育"),
                choice("已婚已育", "已婚已育"),
                freeText("具体情况", "填写结婚年龄、配偶及子女情况", "如：26岁结婚，育有1子"),
            ),
        ),
        FallbackQuestion(
            "婚育史 · 月经史", "月经情况如何（初潮年龄、经期/周期、末次月经）？",
            listOf(
                choice("已绝经", "已绝经，填写绝经年龄"),
                freeText("月经情况", "填写初潮、周期、经期、经量及末次月经", "如：14岁初潮，5/28天，LMP 2026-12-10"),
            ),
        ),
        FallbackQuestion(
            "家族史", "家族中有无类似疾病、遗传性疾病或传染病史？",
            listOf(
                choice("否认家族史", "否认家族遗传病及类似疾病史"),
                freeText("家族史", "填写亲属疾病情况", "如：父亲患高血压"),
            ),
        ),
    )

    /** Deterministic next question used when the model keeps repeating; returns null if all fallback topics are covered. */
    fun nextFallbackQuestion(asked: List<String>): FallbackQuestion? {
        val askedTopics = asked.map { questionTopic(it) }.filter { it.isNotEmpty() }.toSet()
        return FALLBACK_QUESTIONS.firstOrNull { item ->
            val topic = questionTopic(item.question)
            topic !in askedTopics && !isDuplicateQuestion(item.question, asked)
        }
    }

    fun autoFinishedSummary(answered: Int): String =
        "已记录 $answered 个问诊问题；为避免重复提问，本次问诊自动结束。请核对各章节草稿，仍需核实的内容可在草稿中直接补充后一次性写入病历。"
}

object AiParser {
    private fun str(el: JsonElement?): String = when (el) {
        is JsonPrimitive -> el.contentOrNull.orEmpty().trim()
        else -> ""
    }

    private fun arr(root: JsonObject, key: String): List<JsonElement> = (root[key] as? JsonArray)?.toList() ?: emptyList()

    private fun extractObject(content: String): JsonObject? {
        var text = content.trim()
        if (text.startsWith("```")) {
            text = text.replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```$"), "")
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            AppJson.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun elementText(el: JsonElement): String {
        if (el is JsonPrimitive) return el.contentOrNull.orEmpty().trim()
        if (el is JsonObject) {
            val name = str(el["name"]).ifEmpty { str(el["disease"]).ifEmpty { str(el["title"]) } }
            val support = str(el["support"]).ifEmpty { str(el["supports"]) }
            val against = str(el["against"]).ifEmpty { str(el["againstSupport"]) }
            val desc = str(el["description"]).ifEmpty { str(el["detail"]) }
            return when {
                name.isNotEmpty() && (support.isNotEmpty() || against.isNotEmpty()) ->
                    listOf(name, if (support.isNotEmpty()) "支持：$support" else "", if (against.isNotEmpty()) "不支持/待排：$against" else "").filter { it.isNotEmpty() }.joinToString("；")
                name.isNotEmpty() && desc.isNotEmpty() -> "$name：$desc"
                name.isNotEmpty() -> name
                desc.isNotEmpty() -> desc
                else -> ""
            }
        }
        return ""
    }

    private fun normalizeSeverity(raw: String): String {
        val s = raw.lowercase()
        return when {
            s.contains("crit") || s.contains("error") || s.contains("high") || s.contains("严重") || s.contains("危急") -> "critical"
            s.contains("info") || s.contains("low") || s.contains("提示") -> "info"
            else -> "warning"
        }
    }

    private fun normalizeConfidence(raw: String): String {
        val s = raw.lowercase()
        return when {
            s.contains("high") || s.contains("高") -> "high"
            s.contains("low") || s.contains("低") -> "low"
            else -> "medium"
        }
    }

    private fun normalizeInputType(raw: String): String {
        val s = raw.lowercase()
        return when {
            s == "choice" || s == "quick" || s == "direct" || s == "select" || s == "boolean" || s == "yesno" || s.contains("直接") || s.contains("选择") -> "choice"
            s == "number" || s == "int" || s == "integer" || s.contains("整数") -> "number"
            s == "decimal" || s == "float" || s == "double" || s.contains("小数") -> "decimal"
            s == "textarea" || s == "multiline" -> "textarea"
            else -> "text"
        }
    }

    /** Parses the next consultation step. Returns a plain-text step when the model did not follow JSON. */
    fun parseConsult(content: String): app.easycase.data.ConsultStep {
        val root = extractObject(content)
            ?: return app.easycase.data.ConsultStep(
                stage = "AI 回复",
                question = content.trim().take(4000).ifEmpty { "AI 未返回有效内容，请重试。" },
                finished = false,
                plainText = content.trim().take(4000),
            )
        val finished = str(root["finished"]).lowercase() == "true" || (root["finished"] as? JsonPrimitive)?.contentOrNull == "true"
        val options = mutableListOf<app.easycase.data.ConsultOption>()
        if (!finished) {
            for (el in arr(root, "options")) {
                val obj = el as? JsonObject
                val label: String
                val hint: String
                val placeholder: String
                val inputType: String
                val unit: String
                if (obj != null) {
                    label = str(obj["label"]).ifEmpty { str(obj["text"]).ifEmpty { str(obj["title"]) } }
                    hint = str(obj["hint"]).ifEmpty { str(obj["description"]) }
                    placeholder = str(obj["placeholder"]).ifEmpty { str(obj["example"]) }
                    inputType = normalizeInputType(str(obj["inputType"]).ifEmpty { str(obj["input"]) })
                    unit = str(obj["unit"])
                } else {
                    label = elementText(el)
                    hint = ""
                    placeholder = ""
                    inputType = "text"
                    unit = ""
                }
                if (label.isEmpty() || options.any { it.label == label }) continue
                // A plain "text" option with neither a hint nor a placeholder is a self-contained answer
                // (older prompts / models that omitted inputType=choice): let a single tap advance.
                val resolvedType = if (inputType == "text" && hint.isBlank() && placeholder.isBlank()) "choice" else inputType
                options.add(
                    app.easycase.data.ConsultOption(
                        label = label.take(24),
                        hint = hint.take(120),
                        placeholder = placeholder.take(120),
                        inputType = resolvedType,
                        unit = unit.take(16),
                    )
                )
                if (options.size >= 8) break
            }
        }
        val drafts = linkedMapOf<String, String>()
        (root["drafts"] as? JsonObject)?.let { obj ->
            for ((rawKey, rawValue) in obj) {
                val key = rawKey.trim()
                val value = str(rawValue)
                if (key.isNotEmpty() && value.isNotEmpty()) drafts[key] = value.take(4000)
            }
        }
        if (drafts.isEmpty()) {
            val legacyDraft = str(root["draft"])
            if (legacyDraft.isNotEmpty()) drafts["hpi.story"] = legacyDraft.take(4000)
        }
        val draft = drafts["hpi.story"].orEmpty()
        return app.easycase.data.ConsultStep(
            stage = str(root["stage"]).ifEmpty { if (finished) "问诊小结" else "问诊方向" },
            question = str(root["question"]).ifEmpty { if (finished) "本次问诊已采集完成。" else "下一步想了解哪个方向？" },
            options = options,
            finished = finished,
            summary = str(root["summary"]),
            draft = draft,
            drafts = drafts,
        )
    }

    fun parse(content: String, mode: String, template: Template): AiReport {
        val root = extractObject(content)
            ?: return AiReport(
                source = "ai", mode = mode, score = 0,
                summary = content.trim().take(4000).ifEmpty { "AI 未返回有效内容，请重试。" },
            )
        val score = str(root["score"]).toDoubleOrNull()?.toInt()?.coerceIn(0, 100) ?: 0
        val summary = str(root["summary"]).ifEmpty { if (mode == AiPrompts.MODE_REVIEW) "AI 审核完成。" else "AI 处理完成。" }
        val fields = RecordEngine.fieldMap(template)

        val issues = mutableListOf<ReviewIssue>()
        for (el in arr(root, "issues")) {
            val obj = el as? JsonObject ?: continue
            val message = str(obj["message"])
            val title = str(obj["title"]).ifEmpty { "AI 提示" }
            if (message.isEmpty() && title == "AI 提示") continue
            var fieldId = str(obj["fieldId"]).ifEmpty { str(obj["field"]) }
            val field = fields[fieldId]
            if (field == null || field.type == "computed") fieldId = ""
            val sectionId = if (fieldId.isNotEmpty()) RecordEngine.locate(template, fieldId)?.first?.id.orEmpty() else ""
            issues.add(
                ReviewIssue(
                    severity = normalizeSeverity(str(obj["severity"])),
                    fieldId = fieldId,
                    sectionId = sectionId,
                    title = title,
                    message = message,
                    suggestion = str(obj["suggestion"]).ifEmpty { str(obj["advice"]) },
                )
            )
            if (issues.size >= 16) break
        }
        val redFlags = arr(root, "redFlags").map { elementText(it) }.filter { it.isNotEmpty() }.take(10)
        val differentials = arr(root, "differentials").map { elementText(it) }.filter { it.isNotEmpty() }.take(10)
        val questions = arr(root, "questions").map { elementText(it) }.filter { it.isNotEmpty() }.take(10)

        val patches = mutableListOf<AiPatch>()
        if (mode != AiPrompts.MODE_REVIEW) {
            for (el in arr(root, "patches")) {
                val obj = el as? JsonObject ?: continue
                val fieldId = str(obj["fieldId"]).ifEmpty { str(obj["field"]) }
                val value = str(obj["value"]).ifEmpty { str(obj["newValue"]) }
                val located = RecordEngine.locate(template, fieldId) ?: continue
                if (located.second.type == "computed" || value.isEmpty()) continue
                if (patches.any { it.fieldId == fieldId }) continue
                patches.add(
                    AiPatch(
                        fieldId = fieldId,
                        sectionTitle = located.first.title,
                        label = located.second.label,
                        value = value,
                        reason = str(obj["reason"]).ifEmpty { str(obj["explanation"]) },
                        confidence = normalizeConfidence(str(obj["confidence"])),
                    )
                )
                if (patches.size >= 20) break
            }
        }
        return AiReport(
            source = "ai",
            mode = mode,
            score = if (mode == AiPrompts.MODE_REVIEW) score else 0,
            summary = summary,
            issues = issues.sortedBy {
                when (it.severity) {
                    "critical" -> 0
                    "warning" -> 1
                    else -> 2
                }
            },
            redFlags = redFlags,
            differentials = differentials,
            questions = questions,
            patches = patches,
        )
    }
}
