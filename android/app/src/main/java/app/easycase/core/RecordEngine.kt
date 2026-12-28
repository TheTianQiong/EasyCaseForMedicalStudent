package app.easycase.core

import app.easycase.data.AiPatch
import app.easycase.data.AppJson
import app.easycase.data.BackupEnvelope
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.ChecklistItem
import app.easycase.data.FieldDef
import app.easycase.data.PatientInfo
import app.easycase.data.RecordEnvelope
import app.easycase.data.ReviewIssue
import app.easycase.data.AiReport
import app.easycase.data.SectionDef
import app.easycase.data.Template
import app.easycase.data.TemplateProgress
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure, platform-independent rules for EasyCase.
 * The Windows client mirrors this file one-to-one (windows/EasyCase/Core/RecordEngine.cs).
 */
object RecordEngine {
    const val GUIDE_ONSET = "_guide.onset"
    const val GUIDE_ONSET_NUM = "_guide.onsetNum"
    const val GUIDE_ONSET_UNIT = "_guide.onsetUnit"
    const val GUIDE_MAIN = "_guide.main"
    const val GUIDE_ASSOCIATED = "_guide.associated"
    const val GUIDE_TREATMENT = "_guide.treatment"
    const val GUIDE_GENERAL = "_guide.general"

    private val DURATION_REGEX = Regex(
        """[0-9０-９一二两三四五六七八九十半数]+\s*[⁰¹²³⁴⁵⁶⁷⁸⁹⁺\-]*\s*(余)?\s*(分钟|小时|天|日|周|月|年)"""
    )
    private val HPI_QUALITY_WORDS = listOf(
        "伴", "无", "曾", "治疗", "就诊", "精神", "食欲", "睡眠", "体重", "大小便", "缓解", "加重", "诱因"
    )
    private val NEGATIONS = listOf("否认", "未见", "没有", "不伴", "无明显", "无", "未", "不")
    private val VITAL_CORE = setOf("vitals.temp", "vitals.pulse", "vitals.resp", "vitals.sbp", "vitals.dbp", "vitals.spo2")

    // ------------------------------------------------------------------ helpers

    fun nowIso(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    fun todayYmd(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date())
    }

    fun stampForFile(): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
        return fmt.format(Date())
    }

    fun newId(): String = UUID.randomUUID().toString()

    fun isApplicable(field: FieldDef, patient: PatientInfo): Boolean =
        field.appliesTo != "female" || patient.gender == "female"

    fun isItemApplicable(item: ChecklistItem, patient: PatientInfo): Boolean =
        item.appliesTo != "female" || patient.gender == "female"

    fun allFields(template: Template): List<FieldDef> = template.sections.flatMap { it.fields }

    fun fieldMap(template: Template): Map<String, FieldDef> = allFields(template).associateBy { it.id }

    fun locate(template: Template, fieldId: String): Pair<SectionDef, FieldDef>? {
        for (section in template.sections) {
            val field = section.fields.firstOrNull { it.id == fieldId }
            if (field != null) return section to field
        }
        return null
    }

    fun parseDouble(raw: String?): Double? = raw?.trim()?.replace(',', '.')?.toDoubleOrNull()

    fun fmtNum(value: Double): String =
        if (value == floor(value)) value.toInt().toString() else String.format(Locale.US, "%.1f", value)

    fun bmi(values: Map<String, String>): Double? {
        val h = parseDouble(values["vitals.height"]) ?: return null
        val w = parseDouble(values["vitals.weight"]) ?: return null
        if (h !in 50.0..250.0 || w !in 2.0..500.0) return null
        return w / ((h / 100.0) * (h / 100.0))
    }

    fun computedValue(field: FieldDef, values: Map<String, String>): String {
        if (field.type != "computed") return values[field.id]?.trim().orEmpty()
        return when (field.formula) {
            "bmi" -> bmi(values)?.let { String.format(Locale.US, "%.1f", it) } ?: ""
            else -> ""
        }
    }

    /** Text shown inside a computed field box, e.g. "22.9 kg/m²" or "—". */
    fun computedDisplay(field: FieldDef, values: Map<String, String>): String {
        val v = computedValue(field, values)
        return if (v.isEmpty()) "—" else if (field.unit.isNotBlank()) "$v ${field.unit}" else v
    }

    /** Text appended when a quick chip is tapped. */
    fun applySuggestion(field: FieldDef, current: String, suggestion: String): String {
        val cur = current.trim()
        if (field.type == "text" || cur.isEmpty()) return suggestion
        val normal = field.normal?.trim()
        if (!normal.isNullOrEmpty() && cur == normal) return suggestion
        val sep = if (cur.endsWith("。") || cur.endsWith("；") || cur.endsWith(";") || cur.endsWith("，")) "" else "；"
        return cur + sep + suggestion
    }

    // ------------------------------------------------- {{num}} numeric tokens

    const val NUM_TOKEN = "{{num}}"

    private val NUM_UNIT_REGEX = Regex("^\\s*(小时|分钟|mmol/L|mmHg|ml|kg|cm|天|日|周|月|年|岁|次|分|时|层|支|两|片|℃|%)")

    fun hasNumToken(text: String?): Boolean = text?.contains(NUM_TOKEN) == true

    fun countNumTokens(text: String?): Int {
        if (text == null) return 0
        var count = 0
        var from = 0
        while (true) {
            val idx = text.indexOf(NUM_TOKEN, from)
            if (idx < 0) return count
            count++
            from = idx + NUM_TOKEN.length
        }
    }

    /** Text shown in placeholders / suggestion chips where {{num}} will prompt for a number. */
    fun displayTemplate(text: String?): String = (text ?: "").replace(NUM_TOKEN, "（数字）")

    /** Unit-like text right after the token (e.g. "天" in "{{num}}天前") for the numeric keyboard dialog label. */
    fun numTokenUnitHint(text: String?, tokenIndex: Int): String {
        val s = text ?: return ""
        var from = 0
        repeat(tokenIndex + 1) {
            val idx = s.indexOf(NUM_TOKEN, from)
            if (idx < 0) return ""
            from = idx + NUM_TOKEN.length
        }
        return NUM_UNIT_REGEX.find(s.substring(from))?.groupValues?.get(1).orEmpty()
    }

    /** Replaces each {{num}} occurrence in order with the supplied numeric strings. */
    fun fillNumTokens(text: String?, nums: List<String>): String {
        var out = text ?: ""
        for (n in nums) {
            val idx = out.indexOf(NUM_TOKEN)
            if (idx < 0) break
            out = out.substring(0, idx) + n.trim() + out.substring(idx + NUM_TOKEN.length)
        }
        return out
    }

    /** Multi-select fields are stored as labels joined by "；". */
    fun parseMulti(value: String): List<String> = value.split('；').map { it.trim() }.filter { it.isNotEmpty() }

    fun toggleMulti(current: String, option: String, options: List<String>): String {
        val selected = parseMulti(current).toMutableSet()
        if (!selected.remove(option)) selected.add(option)
        return options.filter { it in selected }.joinToString("；")
    }

    // ------------------------------------------------------------ guided HPI

    fun composeHpi(values: Map<String, String>): String {
        fun clean(key: String): String = values[key]?.trim().orEmpty()
        fun stripTail(s: String): String = s.trimEnd('，', ',', '。', '.', '；', ';', '、', ' ')
        val onsetNum = clean(GUIDE_ONSET_NUM).replace("，", "").replace(",", "")
        val onsetUnit = clean(GUIDE_ONSET_UNIT)
        val onsetRaw = stripTail(clean(GUIDE_ONSET)).removePrefix("患者")
        val onset = buildString {
            if (onsetNum.isNotEmpty()) append(onsetNum).append(onsetUnit.ifEmpty { "天" }).append("前")
            if (onsetRaw.isNotEmpty()) {
                if (isNotEmpty() && !onsetRaw.startsWith("，") && !onsetRaw.startsWith(",")) append("，")
                append(onsetRaw)
            }
        }
        val main = stripTail(clean(GUIDE_MAIN))
        val sb = StringBuilder()
        if (onset.isNotEmpty()) sb.append("患者").append(onset)
        if (main.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append("，")
            sb.append(main)
        }
        if (sb.isNotEmpty()) sb.append("。")
        for (key in listOf(GUIDE_ASSOCIATED, GUIDE_TREATMENT, GUIDE_GENERAL)) {
            val part = stripTail(clean(key))
            if (part.isNotEmpty()) sb.append(part).append("。")
        }
        return sb.toString()
    }

    // -------------------------------------------------------------- progress

    fun progress(record: CaseRecord, template: Template): TemplateProgress {
        val p = record.patient
        val baselineDone = listOf(p.name, p.gender, p.age).count { it.isNotBlank() }
        var reqTotal = 3
        var reqDone = baselineDone
        val secDone = linkedMapOf<String, Int>("patient" to baselineDone)
        val secTotal = linkedMapOf<String, Int>("patient" to 3)
        for (section in template.sections) {
            var st = 0
            var sd = 0
            for (field in section.fields) {
                if (field.type == "computed" || !isApplicable(field, record.patient)) continue
                if (!field.required) continue
                st++
                reqTotal++
                if (record.values[field.id]?.isNotBlank() == true) {
                    sd++
                    reqDone++
                }
            }
            secTotal[section.id] = st
            secDone[section.id] = sd
        }
        var highTotal = 0
        var highDone = 0
        var clTotal = 0
        var clDone = 0
        for (item in template.checklist) {
            if (!isItemApplicable(item, record.patient)) continue
            clTotal++
            val done = record.checklist[item.id] == true
            if (done) clDone++
            if (item.priority == "high") {
                highTotal++
                if (done) highDone++
            }
        }
        return TemplateProgress(
            requiredTotal = reqTotal,
            requiredDone = reqDone,
            highTotal = highTotal,
            highDone = highDone,
            checklistTotal = clTotal,
            checklistDone = clDone,
            sectionDone = secDone,
            sectionTotal = secTotal,
        )
    }

    // ----------------------------------------------------------- local review

    private fun isNegatedBefore(text: String, index: Int): Boolean {
        val start = maxOf(0, index - 6)
        val window = text.substring(start, index)
        return NEGATIONS.any { window.contains(it) }
    }

    private fun hasAffirmedKeyword(text: String, keyword: String): Boolean {
        if (keyword.isEmpty()) return false
        var from = 0
        while (true) {
            val idx = text.indexOf(keyword, from)
            if (idx < 0) return false
            if (!isNegatedBefore(text, idx)) return true
            from = idx + keyword.length
        }
    }

    fun evidenceText(record: CaseRecord): String =
        record.values.entries.filter { !it.key.startsWith("_") }.joinToString("\n") { it.value }

    fun matchRedFlags(record: CaseRecord, template: Template): List<String> {
        val text = evidenceText(record)
        if (text.isBlank()) return emptyList()
        val out = mutableListOf<String>()
        for (rule in template.redFlags) {
            val anyHit = rule.keywords.any { hasAffirmedKeyword(text, it) }
            if (!anyHit) continue
            val allRequired = rule.requires.all { hasAffirmedKeyword(text, it) }
            if (allRequired) out.add(rule.message)
        }
        return out
    }

    private fun titleOf(message: String): String {
        val idx = message.indexOf('：')
        return if (idx in 1..24) message.substring(0, idx) else "临床警示"
    }

    private fun vitalCriticalAlerts(record: CaseRecord, template: Template): List<String> {
        val fields = fieldMap(template)
        val v = record.values
        val alerts = mutableListOf<String>()
        val spo2 = parseDouble(v["vitals.spo2"])
        if ("vitals.spo2" in fields && spo2 != null && spo2 < 90)
            alerts.add("SpO₂ < 90%：立即评估氧合与气道，给予氧疗并排查低氧原因。")
        val sbp = parseDouble(v["vitals.sbp"])
        if ("vitals.sbp" in fields && sbp != null && sbp < 90)
            alerts.add("收缩压 < 90 mmHg：警惕休克，评估组织灌注并建立静脉通路。")
        val dbp = parseDouble(v["vitals.dbp"])
        if ("vitals.sbp" in fields && "vitals.dbp" in fields && sbp != null && dbp != null && (sbp >= 180 || dbp >= 110))
            alerts.add("血压显著升高（≥180/110 mmHg）：评估高血压急症及靶器官损害。")
        val pulse = parseDouble(v["vitals.pulse"])
        if ("vitals.pulse" in fields && pulse != null && (pulse > 120 || pulse < 50))
            alerts.add("脉搏异常（>120 或 <50 次/分）：复查并完善心电图，评估血流动力学。")
        val resp = parseDouble(v["vitals.resp"])
        if ("vitals.resp" in fields && resp != null && resp > 30)
            alerts.add("呼吸频率 >30 次/分：警惕呼吸窘迫，评估氧合与通气。")
        val temp = parseDouble(v["vitals.temp"])
        if ("vitals.temp" in fields && temp != null && (temp >= 39.5 || temp <= 35.0))
            alerts.add("体温异常（≥39.5℃ 或 ≤35.0℃）：评估高热或低体温原因并处理。")
        return alerts
    }

    fun localReport(record: CaseRecord, template: Template, catalog: Catalog): AiReport {
        val issues = mutableListOf<ReviewIssue>()
        val prog = progress(record, template)
        val p = record.patient

        // 0. Baseline patient information (name / gender / age)
        val baseline = listOf(
            Triple("patient.name", "姓名", p.name),
            Triple("patient.gender", "性别", p.gender),
            Triple("patient.age", "年龄", p.age),
        )
        for ((fid, label, value) in baseline) {
            if (value.isBlank()) {
                issues.add(
                    ReviewIssue(
                        severity = "warning", fieldId = fid, sectionId = "patient",
                        title = "未填写：患者$label",
                        message = "患者基本信息（页首）必填项，请先完善。",
                        suggestion = "在「患者基本信息」中填写$label。",
                    )
                )
            }
        }

        // 1. Missing required fields
        for (section in template.sections) {
            for (field in section.fields) {
                if (field.type == "computed" || !isApplicable(field, p) || !field.required) continue
                if (record.values[field.id].isNullOrBlank()) {
                    val suggestion = buildString {
                        if (!field.normal.isNullOrBlank()) append("可参考：").append(field.normal)
                        else if (field.suggestions.isNotEmpty()) append("可点击快捷短语：").append(field.suggestions.first())
                        else append("请结合问诊/查体结果填写。")
                    }
                    issues.add(
                        ReviewIssue(
                            severity = "warning",
                            fieldId = field.id,
                            sectionId = section.id,
                            title = "未填写：${field.label}",
                            message = "「${section.title}」必填项。" + field.hint,
                            suggestion = suggestion,
                        )
                    )
                }
            }
        }

        // 2. Abnormal vitals
        for (section in template.sections) {
            for (field in section.fields) {
                if (field.type != "number" || (field.warnLow == null && field.warnHigh == null)) continue
                val raw = record.values[field.id]?.trim().orEmpty()
                if (raw.isEmpty()) continue
                val num = parseDouble(raw)
                if (num == null) {
                    issues.add(
                        ReviewIssue(
                            severity = "info", fieldId = field.id, sectionId = section.id,
                            title = "数值格式待确认：${field.label}",
                            message = "当前填写“$raw”，无法识别为数字，请核对后填写数值。",
                        )
                    )
                    continue
                }
                val low = field.warnLow
                val high = field.warnHigh
                if ((low != null && num < low) || (high != null && num > high)) {
                    val range = buildString {
                        append("超出常见参考范围（")
                        if (low != null && high != null) append("${fmtNum(low)}–${fmtNum(high)}")
                        else if (low != null) append("≥${fmtNum(low)}")
                        else if (high != null) append("≤${fmtNum(high)}")
                        append(field.unit).append("）")
                    }
                    issues.add(
                        ReviewIssue(
                            severity = "warning", fieldId = field.id, sectionId = section.id,
                            title = "${field.label}异常：$raw${field.unit}",
                            message = "$range，请复核测量并评估病情。",
                            suggestion = "结合患者基础水平与临床表现判断，必要时复查。",
                        )
                    )
                }
            }
        }

        // 3. Red flags (template rules + critical vitals)
        val redFlags = mutableListOf<String>()
        redFlags.addAll(matchRedFlags(record, template))
        redFlags.addAll(vitalCriticalAlerts(record, template))
        for (message in redFlags) {
            issues.add(ReviewIssue(severity = "critical", title = titleOf(message), message = message))
        }

        // 4. Unchecked checklist highlights
        val uncheckedHigh = template.checklist.filter {
            isItemApplicable(it, p) && it.priority == "high" && record.checklist[it.id] != true
        }
        if (uncheckedHigh.isNotEmpty()) {
            issues.add(
                ReviewIssue(
                    severity = "info",
                    title = "问诊清单还有 ${uncheckedHigh.size} 项重点条目未确认",
                    message = uncheckedHigh.take(6).joinToString("；") { it.text } + if (uncheckedHigh.size > 6) " 等" else "",
                    suggestion = "逐项核对；患者否认或病历中已记录后，在「问诊清单」勾选确认。",
                )
            )
        }

        // 5. Quality checks
        val chief = record.values["chief.complaint"]?.trim().orEmpty()
        val hpi = record.values["hpi.story"]?.trim().orEmpty()
        val aux = record.values["aux.results"]?.trim().orEmpty()
        val chiefHasDuration = chief.isNotEmpty() && DURATION_REGEX.containsMatchIn(chief)
        if (chief.isNotEmpty() && !chiefHasDuration) {
            issues.add(
                ReviewIssue(
                    severity = "warning", fieldId = "chief.complaint", sectionId = "chief",
                    title = "主诉缺少持续时间",
                    message = "主诉应包含主要症状（或体征）及持续时间，例如“发热3天”“胸痛2小时”。",
                    suggestion = "补充持续时间；症状较多时按发生先后排列，一般不超过 20 字。",
                )
            )
        }
        val qualityWords = HPI_QUALITY_WORDS.count { hpi.contains(it) }
        val hpiLongEnough = hpi.length >= 30
        val hpiRichEnough = qualityWords >= 2
        if (hpi.isNotEmpty() && !hpiLongEnough) {
            issues.add(
                ReviewIssue(
                    severity = "warning", fieldId = "hpi.story", sectionId = "hpi",
                    title = "现病史描述过于简略（${hpi.length} 字）",
                    message = "建议按时间顺序补充起病时间与诱因、主要症状特点、伴随症状及重要阴性症状、诊治经过和一般情况。",
                    suggestion = "使用「引导式采集」逐项填写后一键合成现病史草稿，再按实际病情修改。",
                )
            )
        } else if (hpi.isNotEmpty() && !hpiRichEnough) {
            issues.add(
                ReviewIssue(
                    severity = "info", fieldId = "hpi.story", sectionId = "hpi",
                    title = "现病史要素可能不完整",
                    message = "现病史中较少出现伴随症状、阴性症状、诊治经过或一般情况的描述，建议核对是否遗漏。",
                    suggestion = "检查是否写明：伴发症状、有鉴别意义的阴性症状、院外诊治经过、发病以来一般情况。",
                )
            )
        }

        val qualityChecks = listOf(
            hpiLongEnough && hpiRichEnough,
            hpi.isNotEmpty() && qualityWords >= 2,
            chiefHasDuration,
            aux.isNotEmpty(),
        )
        val qualityRatio = qualityChecks.count { it } / 4.0
        val score = (75.0 * prog.requiredRatio + 15.0 * (if (prog.highTotal == 0) 1.0 else prog.highDone.toDouble() / prog.highTotal) + 10.0 * qualityRatio)
            .roundToInt().coerceIn(0, 100)

        val sorted = issues.sortedBy {
            when (it.severity) {
                "critical" -> 0
                "warning" -> 1
                else -> 2
            }
        }
        val critical = sorted.count { it.severity == "critical" }
        val warn = sorted.count { it.severity == "warning" }
        val info = sorted.count { it.severity == "info" }
        val summary = buildString {
            append("本地规则检查：必填项 ${prog.requiredDone}/${prog.requiredTotal}，")
            append("重点问诊 ${prog.highDone}/${prog.highTotal}；")
            append("临床警示 $critical 项、待完善 $warn 项、提示 $info 项。")
            if (critical == 0) append("未触发科室红旗规则。")
            append("本结果由内置规则生成，不含生成式 AI 分析。")
        }
        return AiReport(
            source = "local",
            mode = "local",
            score = score,
            summary = summary,
            issues = sorted,
            redFlags = redFlags,
            differentials = template.differentials,
            questions = uncheckedHigh.take(8).map { it.text },
        )
    }

    // ------------------------------------------------------------ text export

    private fun orDash(s: String?): String = if (s.isNullOrBlank()) "—" else s.trim()

    private val VITAL_SHORT = mapOf(
        "vitals.temp" to "T", "vitals.pulse" to "P", "vitals.resp" to "R", "vitals.spo2" to "SpO₂"
    )

    private fun appendVitals(sb: StringBuilder, section: SectionDef, record: CaseRecord) {
        val fields = section.fields.associateBy { it.id }
        val v = record.values
        val core = mutableListOf<String>()
        fields["vitals.temp"]?.let { core.add("T ${v["vitals.temp"]?.ifBlank { "—" } ?: "—"}${it.unit}") }
        fields["vitals.pulse"]?.let { core.add("P ${v["vitals.pulse"]?.ifBlank { "—" } ?: "—"}${it.unit}") }
        fields["vitals.resp"]?.let { core.add("R ${v["vitals.resp"]?.ifBlank { "—" } ?: "—"}${it.unit}") }
        if (fields.containsKey("vitals.sbp") || fields.containsKey("vitals.dbp")) {
            val unit = fields["vitals.sbp"]?.unit ?: fields["vitals.dbp"]?.unit ?: "mmHg"
            val sbp = v["vitals.sbp"]?.ifBlank { "—" } ?: "—"
            val dbp = v["vitals.dbp"]?.ifBlank { "—" } ?: "—"
            core.add("BP $sbp/$dbp$unit")
        }
        fields["vitals.spo2"]?.let { core.add("SpO₂ ${v["vitals.spo2"]?.ifBlank { "—" } ?: "—"}${it.unit}") }

        val others = mutableListOf<String>()
        for (field in section.fields) {
            if (field.id in VITAL_CORE) continue
            val value = computedValue(field, v)
            if (value.isEmpty()) continue
            others.add("${field.label.removeSuffix("（自动计算）")} $value${if (field.unit.isNotBlank()) " ${field.unit}" else ""}")
        }
        if (core.isEmpty() && others.isEmpty()) {
            sb.append("生命体征\n（未填写）\n\n")
            return
        }
        sb.append("生命体征\n")
        if (core.isNotEmpty()) sb.append(core.joinToString("  ")).append('\n')
        if (others.isNotEmpty()) sb.append(others.joinToString("  ")).append('\n')
        sb.append('\n')
    }

    fun formatText(record: CaseRecord, template: Template, catalog: Catalog): String {
        val p = record.patient
        val sb = StringBuilder()
        fun line(s: String = "") { sb.append(s).append('\n') }

        line("入 院 记 录")
        line("（${template.name}）")
        line()
        val gender = catalog.patientFields.genders.firstOrNull { it.code == p.gender }?.label ?: "—"
        val unit = catalog.patientFields.ageUnits.firstOrNull { it.code == p.ageUnit }?.label ?: ""
        val age = (p.age.trim() + unit).trim()
        line("姓名：${orDash(p.name)}    性别：$gender    年龄：${orDash(age)}")
        line("职业：${orDash(p.occupation)}    婚姻：${orDash(p.maritalStatus)}")
        line("出生地：${orDash(p.birthPlace)}")
        line("现住址：${orDash(p.address)}")
        line("入院日期：${orDash(p.admissionDate)}    记录日期：${orDash(p.recordDate)}")
        line("病史陈述者：${orDash(p.source)}    可靠程度：${orDash(p.reliability)}")
        val dept = listOf(p.institution.trim(), p.ward.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        line("科室/病区：${orDash(dept)}    床号：${orDash(p.bedNo)}")
        line("记录者：${orDash(p.recorder)}")
        line()

        for (section in template.sections) {
            if (section.id == "vitals") {
                appendVitals(sb, section, record)
                continue
            }
            val fields = section.fields.filter { isApplicable(it, p) && it.type != "computed" }
            if (fields.isEmpty()) continue
            val block = StringBuilder()
            if (fields.size == 1) {
                val f = fields[0]
                val value = record.values[f.id]?.trim().orEmpty()
                val title = when (section.id) {
                    "chief" -> "主诉"
                    "hpi" -> "现病史"
                    "aux" -> "辅助检查"
                    "repro" -> if (p.gender != "female") "婚育史" else section.title
                    else -> section.title
                }
                val display = value.ifEmpty { "（未填写）" }
                if (value.contains('\n')) {
                    block.append(title).append("：\n").append(display).append("\n\n")
                } else {
                    block.append(title).append("：").append(display).append("\n\n")
                }
            } else {
                val lines = mutableListOf<String>()
                for (f in fields) {
                    val value = record.values[f.id]?.trim().orEmpty()
                    if (value.isEmpty() && !f.required) continue
                    val display = value.ifEmpty { "（未填写）" }
                    if (display.contains('\n')) {
                        lines.add("${f.label}：")
                        lines.add(display)
                    } else {
                        lines.add("${f.label}：$display")
                    }
                }
                if (lines.isNotEmpty()) {
                    val sectionTitle = if (section.id == "repro" && p.gender != "female") "婚育史" else section.title
                    block.append(sectionTitle).append('\n')
                    lines.forEach { block.append(it).append('\n') }
                    block.append('\n')
                }
            }
            sb.append(block)
        }
        line("                          记录者签名：${p.recorder.ifBlank { "____________" }}")
        line("                          日期：${p.recordDate.ifBlank { "____________" }}")
        return sb.toString().trimEnd() + "\n"
    }

    // ----------------------------------------------------------- import/export

    fun exportRecordJson(record: CaseRecord): String =
        AppJson.encodeToString(RecordEnvelope.serializer(), RecordEnvelope(exportedAt = nowIso(), record = record))

    fun exportBackupJson(records: List<CaseRecord>): String =
        AppJson.encodeToString(BackupEnvelope.serializer(), BackupEnvelope(exportedAt = nowIso(), records = records))

    fun parseImport(text: String): List<CaseRecord> {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "文件内容为空" }
        val root = AppJson.parseToJsonElement(trimmed) as? JsonObject
            ?: throw IllegalArgumentException("无法识别的文件格式")
        val kind = (root["kind"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return when {
            kind == "easycase.backup" -> {
                val arr = root["records"] as? JsonArray ?: JsonArray(emptyList())
                AppJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(CaseRecord.serializer()), arr)
            }
            kind == "easycase.record" -> {
                val obj = root["record"] as? JsonObject ?: throw IllegalArgumentException("病历文件缺少 record 字段")
                listOf(AppJson.decodeFromJsonElement(CaseRecord.serializer(), obj))
            }
            root.containsKey("records") -> {
                val arr = root["records"] as? JsonArray ?: JsonArray(emptyList())
                AppJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(CaseRecord.serializer()), arr)
            }
            root.containsKey("templateId") && root.containsKey("id") ->
                listOf(AppJson.decodeFromJsonElement(CaseRecord.serializer(), root))
            else -> throw IllegalArgumentException("无法识别的文件格式（需要 .ecase.json 或备份文件）")
        }
    }
}
