package app.easycase.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.FieldDef
import app.easycase.data.PatientInfo
import app.easycase.data.SectionDef
import app.easycase.data.Template
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.max

// ---------------------------------------------------------------------------
// Structured blocks for the printable standard 入院记录 layout (A4)
// ---------------------------------------------------------------------------

sealed class DocBlock {
    data class Title(val title: String, val subtitle: String) : DocBlock()
    /** 顶部基本信息两栏：每行 (左栏, 右栏)。 */
    data class InfoGrid(val rows: List<Pair<String, String>>) : DocBlock()
    /** 居中章节标题（体格检查 / 专科情况 / 辅助检查）。 */
    data class Section(val title: String) : DocBlock()
    /** 左对齐行内加粗标题，如「主诉：」+ 内容。 */
    data class Inline(val title: String, val text: String) : DocBlock()
    /** 首行缩进 2 字符的正文段落，可带加粗前缀「标签：」。 */
    data class Para(val prefix: String, val text: String) : DocBlock()
    /** 整体位于页面右侧的块（初步诊断等），块内左对齐。 */
    data class Right(val prefix: String, val text: String) : DocBlock()
    /** 体格检查生命体征 4 栏无框分栏；每个单元格 (标签, 数值)，行内以加粗「标签：」+ 数值输出。 */
    data class Vitals(val rows: List<List<Pair<String, String>>>) : DocBlock()
    data class Spacer(val height: Float) : DocBlock()
    data class Sign(val text: String) : DocBlock()
}

data class MedicalDocument(
    val patientName: String,
    val templateName: String,
    val accentHex: String,
    val blocks: List<DocBlock>,
)

/** Pure builder (no Android graphics dependency; covered by JVM unit tests). Mirrors the Windows builder. */
object MedicalDocumentBuilder {
    const val VITALS_COLUMNS = 4

    private fun orDash(s: String?): String = if (s.isNullOrBlank()) "—" else s.trim()

    private fun formatDate(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return "____年__月__日"
        val m = Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(.*)$""").matchEntire(s) ?: return s
        val (y, mo, d, rest) = m.destructured
        return "${y}年${mo}月${d}日${rest}"
    }

    private fun clean(v: String): String = v.trim()

    private fun joinValues(values: List<String>): String =
        values.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("；")

    private fun joinProse(values: List<String>): String {
        val parts = values.map { it.trim().trimEnd('。', '；', ';') }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        val joined = parts.joinToString("；")
        return if (joined.last() in "。！？.!?") joined else "$joined。"
    }

    private fun applicable(section: SectionDef, p: PatientInfo): List<FieldDef> =
        section.fields.filter { RecordEngine.isApplicable(it, p) && it.type != "computed" }

    private fun valueOf(record: CaseRecord, id: String): String = record.values[id].orEmpty().trim()

    /** 生命体征分栏单元格：(标签, 数值含单位)。保留模板中存在的全部生命体征项，未填写显示 —。 */
    fun vitalsCells(section: SectionDef, record: CaseRecord): List<Pair<String, String>> {
        val fields = section.fields.associateBy { it.id }
        val v = record.values
        fun raw(id: String): String = v[id].orEmpty().trim()
        fun valUnit(id: String, fallbackUnit: String = ""): String {
            val value = raw(id)
            if (value.isEmpty()) return "—"
            val unit = fields[id]?.unit?.takeIf { it.isNotBlank() } ?: fallbackUnit
            return value + unit
        }
        val cells = mutableListOf<Pair<String, String>>()
        fields["vitals.temp"]?.let { cells.add(it.label.ifBlank { "体温（T）" } to valUnit("vitals.temp")) }
        fields["vitals.pulse"]?.let { cells.add(it.label.ifBlank { "脉搏（P）" } to valUnit("vitals.pulse")) }
        fields["vitals.resp"]?.let { cells.add(it.label.ifBlank { "呼吸（R）" } to valUnit("vitals.resp")) }
        if (fields.containsKey("vitals.sbp") || fields.containsKey("vitals.dbp")) {
            val unit = fields["vitals.sbp"]?.unit?.takeIf { it.isNotBlank() }
                ?: fields["vitals.dbp"]?.unit?.takeIf { it.isNotBlank() } ?: "mmHg"
            val sbp = raw("vitals.sbp").ifEmpty { "—" }
            val dbp = raw("vitals.dbp").ifEmpty { "—" }
            cells.add("血压（BP）" to "$sbp/$dbp$unit")
        }
        fields["vitals.spo2"]?.let { cells.add(it.label.ifBlank { "血氧（SpO₂）" } to valUnit("vitals.spo2")) }
        val coreIds = setOf("vitals.temp", "vitals.pulse", "vitals.resp", "vitals.sbp", "vitals.dbp", "vitals.spo2")
        for (field in section.fields) {
            if (field.id in coreIds) continue
            val computed = RecordEngine.computedValue(field, v)
            val value = computed.ifEmpty { raw(field.id) }
            val label = field.label.removeSuffix("（自动计算）")
            val display = if (value.isEmpty()) "—" else value + field.unit
            cells.add(label to display)
        }
        return cells
    }

    fun vitalsRows(section: SectionDef, record: CaseRecord): List<List<Pair<String, String>>> {
        val cells = vitalsCells(section, record)
        if (cells.isEmpty()) return emptyList()
        val rows = mutableListOf<List<Pair<String, String>>>()
        var index = 0
        while (index < cells.size) {
            val row = mutableListOf<Pair<String, String>>()
            for (col in 0 until VITALS_COLUMNS) {
                row.add(if (index + col < cells.size) cells[index + col] else ("" to ""))
            }
            rows.add(row)
            index += VITALS_COLUMNS
        }
        return rows
    }

    /** 兼容旧调用：每行返回「标签 数值」文本。 */
    fun vitalsLines(section: SectionDef, record: CaseRecord): List<String> {
        val cells = vitalsCells(section, record)
        if (cells.isEmpty()) return listOf("（未填写）")
        return cells.chunked(VITALS_COLUMNS).map { row ->
            row.joinToString("  ") { (label, value) -> if (label.isEmpty()) label else "$label：$value" }.trim()
        }
    }

    fun build(record: CaseRecord, template: Template, catalog: Catalog): MedicalDocument {
        val p = record.patient
        val patientName = p.name.trim().ifEmpty { "未命名患者" }
        val blocks = mutableListOf<DocBlock>()
        blocks.add(DocBlock.Title("入 院 记 录", ""))

        val gender = catalog.patientFields.genders.firstOrNull { it.code == p.gender }?.label ?: "—"
        val unit = catalog.patientFields.ageUnits.firstOrNull { it.code == p.ageUnit }?.label ?: ""
        val age = (p.age.trim() + unit).trim()
        val deptParts = listOf(p.institution.trim(), p.ward.trim()).filter { it.isNotEmpty() }
        val deptText = if (deptParts.isEmpty()) "—" else deptParts.joinToString(" ")
        // 顶部基本信息两栏（左：个人资料；右：入出院与科室资料）；其后的主诉等正文均为单栏。
        val leftInfo = listOf(
            "姓　　名：${orDash(p.name)}",
            "性　　别：$gender",
            "年　　龄：${orDash(age)}",
            "民　　族：${orDash(p.ethnicity)}",
            "婚　　姻：${orDash(p.maritalStatus)}",
            "出 生 地：${orDash(p.birthPlace)}",
            "职　　业：${orDash(p.occupation)}",
            "现 住 址：${orDash(p.address)}",
        )
        val rightInfo = listOf(
            "入院日期：${formatDate(p.admissionDate)}",
            "记录日期：${formatDate(p.recordDate)}",
            "病史陈述者：${orDash(p.source)}",
            "可靠程度：${orDash(p.reliability)}",
            "科室/病区：$deptText",
            "床　　号：${orDash(p.bedNo)}",
            "记 录 者：${orDash(p.recorder)}",
            "",
        )
        val infoRows = leftInfo.indices.map { index -> leftInfo[index] to rightInfo.getOrElse(index) { "" } }
        blocks.add(DocBlock.InfoGrid(infoRows))

        val byId = template.sections.associateBy { it.id }

        // 主诉：「主诉：」加粗行内标题 + 内容
        byId["chief"]?.let { sec ->
            val fields = applicable(sec, p)
            val values = fields.map { valueOf(record, it.id) }.filter { it.isNotEmpty() }
            if (values.isNotEmpty()) {
                blocks.add(DocBlock.Inline("主诉", joinValues(values)))
            } else if (fields.any { it.required }) {
                blocks.add(DocBlock.Inline("主诉", "（未填写）"))
            }
        }

        // 现病史：各科室专科问诊 *_focus 作为补充信息并入同一段
        val focusSections = template.sections.filter { it.id.endsWith("_focus") }
        val hpiSection = byId["hpi"]
        if (hpiSection != null || focusSections.isNotEmpty()) {
            val parts = mutableListOf<String>()
            if (hpiSection != null) {
                for (f in applicable(hpiSection, p)) {
                    val value = valueOf(record, f.id)
                    if (value.isNotEmpty()) parts.add(value)
                }
            }
            for (sec in focusSections) {
                for (f in applicable(sec, p)) {
                    val value = valueOf(record, f.id)
                    if (value.isNotEmpty()) parts.add("${f.label}：$value")
                }
            }
            val text = joinProse(parts).ifEmpty { "（未填写）" }
            blocks.add(DocBlock.Inline("现病史", text))
        }

        // 既往史、个人史、婚育史/月经史、家族史、儿科病史等：行内加粗标题 + 段落
        val specialIds = setOf("chief", "hpi", "vitals", "pe", "aux", "diagnosis", "plan")
        for (sec in template.sections) {
            if (sec.id in specialIds || sec.id.endsWith("_focus") || sec.id.endsWith("_exam") || sec.id.startsWith("custom.")) continue
            if (sec.id == "repro") {
                val fields = applicable(sec, p)
                if (fields.isEmpty()) continue
                val marital = fields.firstOrNull { it.id == "repro.marital" } ?: fields.firstOrNull()
                val menstrual = fields.firstOrNull { it.id == "repro.menstrual" }
                if (marital != null) {
                    val mv = valueOf(record, marital.id)
                    if (mv.isNotEmpty() || marital.required) {
                        blocks.add(DocBlock.Inline("婚育史", mv.ifEmpty { "（未填写）" }))
                    }
                }
                if (p.gender == "female" && menstrual != null) {
                    val fv = valueOf(record, menstrual.id)
                    if (fv.isNotEmpty() || menstrual.required) {
                        blocks.add(DocBlock.Inline("月经史", fv.ifEmpty { "（未填写）" }))
                    }
                }
                continue
            }
            val title = when (sec.id) {
                "family", "peds_family" -> "家族史"
                "peds_birth" -> "出生史"
                "peds_feed" -> "喂养史"
                "peds_growth" -> "生长发育及预防接种史"
                "past" -> "既往史"
                "personal" -> "个人史"
                else -> sec.title
            }
            val fields = applicable(sec, p)
            if (fields.isEmpty()) continue
            val values = fields.map { valueOf(record, it.id) }.filter { it.isNotEmpty() }
            val text = joinProse(values)
            if (text.isNotEmpty()) {
                blocks.add(DocBlock.Inline(title, text))
            } else if (fields.any { it.required }) {
                blocks.add(DocBlock.Inline(title, "（未填写）"))
            }
        }

        // 体格检查：居中标题；生命体征分栏表格 + 系统查体
        val vitalsSection = byId["vitals"]
        val peSection = byId["pe"]
        val peRows = if (peSection != null) {
            applicable(peSection, p).map { it to valueOf(record, it.id) }
                .filter { (f, v) -> v.isNotEmpty() || f.required }
        } else emptyList()
        if (vitalsSection != null || peRows.isNotEmpty()) {
            val peTitle = peSection?.title?.trim().orEmpty().ifEmpty { "体格检查" }
            blocks.add(DocBlock.Section(peTitle))
            if (vitalsSection != null) {
                val rows = vitalsRows(vitalsSection, record)
                if (rows.isNotEmpty()) blocks.add(DocBlock.Vitals(rows))
            }
            for ((f, v) in peRows) blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
        }

        // 专科情况：居中标题，合并各科室 *_exam 章节
        val examRows = mutableListOf<Pair<String, String>>()
        for (sec in template.sections.filter { it.id.endsWith("_exam") }) {
            for (f in applicable(sec, p)) {
                val v = valueOf(record, f.id)
                if (v.isEmpty() && !f.required) continue
                examRows.add(f.label to v.ifEmpty { "（未填写）" })
            }
        }
        if (examRows.isNotEmpty()) {
            blocks.add(DocBlock.Section("专科情况"))
            for ((label, v) in examRows) blocks.add(DocBlock.Para("$label：", v))
        }

        // 辅助检查：居中标题
        byId["aux"]?.let { sec ->
            val rows = applicable(sec, p).map { it to valueOf(record, it.id) }
                .filter { (f, v) -> v.isNotEmpty() || f.required }
            if (rows.isNotEmpty()) {
                blocks.add(DocBlock.Section("辅助检查"))
                if (rows.size == 1) {
                    blocks.add(DocBlock.Para("", rows[0].second.ifEmpty { "（未填写）" }))
                } else {
                    for ((f, v) in rows) blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
                }
            }
        }

        // 诊断：上方「初步诊断」与诊断依据同一左对齐；下方在诊疗计划后再补一个右侧「初步诊断」（与医师签名左对齐）
        var primaryText = ""
        byId["diagnosis"]?.let { sec ->
            val fields = applicable(sec, p)
            val byField = fields.associateBy { it.id }
            val known = setOf("diag.primary", "diag.basis", "diag.differential")
            val primary = byField["diag.primary"]
            if (primary != null) {
                val v = valueOf(record, primary.id)
                if (v.isNotEmpty() || primary.required) {
                    primaryText = v.ifEmpty { "（未填写）" }
                    blocks.add(DocBlock.Inline("初步诊断", primaryText))
                }
            }
            val basis = byField["diag.basis"]
            if (basis != null) {
                val v = valueOf(record, basis.id)
                if (v.isNotEmpty() || basis.required) {
                    blocks.add(DocBlock.Inline("诊断依据", v.ifEmpty { "（未填写）" }))
                }
            }
            val diff = byField["diag.differential"]
            if (diff != null) {
                val v = valueOf(record, diff.id)
                if (v.isNotEmpty() || diff.required) {
                    blocks.add(DocBlock.Inline("鉴别诊断", v.ifEmpty { "（未填写）" }))
                }
            }
            for (f in fields.filter { it.id !in known }) {
                val v = valueOf(record, f.id)
                if (v.isEmpty() && !f.required) continue
                blocks.add(DocBlock.Inline(f.label.ifBlank { "诊断" }, v.ifEmpty { "（未填写）" }))
            }
        }

        // 诊疗计划：行内加粗标题 + 段落
        byId["plan"]?.let { sec ->
            val fields = applicable(sec, p)
            val values = fields.map { valueOf(record, it.id) }.filter { it.isNotEmpty() }
            val text = joinProse(values)
            if (text.isNotEmpty()) {
                blocks.add(DocBlock.Inline("诊疗计划", text))
            } else if (fields.any { it.required }) {
                blocks.add(DocBlock.Inline("诊疗计划", "（未填写）"))
            }
        }

        // 自定义模块：行内加粗标题 + 内容
        for (sec in template.sections.filter { it.id.startsWith("custom.") }) {
            val rows = applicable(sec, p).map { it to valueOf(record, it.id) }
                .filter { (f, v) -> v.isNotEmpty() || f.required }
            if (rows.isEmpty()) continue
            val nonEmpty = rows.filter { it.second.isNotEmpty() }
            if (nonEmpty.isEmpty()) {
                blocks.add(DocBlock.Inline(sec.title.ifBlank { "自定义模块" }, "（未填写）"))
                continue
            }
            val text = if (nonEmpty.size == 1) {
                nonEmpty[0].second
            } else {
                joinProse(nonEmpty.map { (f, v) -> "${f.label}：$v" })
            }
            blocks.add(DocBlock.Inline(sec.title.ifBlank { "自定义模块" }, text))
        }

        // 末尾再补一个「初步诊断」：在诊疗计划（及自定义模块）之后，整体靠右，与「医师签名」左边缘平齐
        if (primaryText.isNotEmpty()) {
            blocks.add(DocBlock.Right("初步诊断", primaryText))
        }
        blocks.add(DocBlock.Spacer(18f))
        blocks.add(DocBlock.Sign("医师签名：" + p.recorder.trim().ifEmpty { "________________" }))
        blocks.add(DocBlock.Sign("日期：" + formatDate(p.recordDate)))
        return MedicalDocument(patientName, template.name, template.accent, blocks)
    }
}

// ---------------------------------------------------------------------------
// Android renderer: multi-page A4 PDF (PdfDocument) + long PNG image (300 DPI)
// ---------------------------------------------------------------------------

object MedicalDocumentRenderer {
    private const val PAGE_W = 595.28f
    private const val PAGE_H = 841.89f
    private const val LEFT = 56f
    private const val RIGHT = 56f
    private const val CONTENT_W = PAGE_W - LEFT - RIGHT
    private const val TOP_FIRST = 54f
    private const val TOP_NEXT = 58f
    private const val BOTTOM = 786f
    private const val LINE_H = 18.4f
    private const val BODY_SIZE = 10.8f
    private const val FIRST_INDENT = BODY_SIZE * 2f
    private const val INFO_H = 16.8f
    private const val INFO_GAP = 16f
    private const val RIGHT_X = 300f
    private const val RIGHT_W = PAGE_W - RIGHT - RIGHT_X
    private const val VITALS_ROW_H = 23f
    private const val PNG_DPI = 300f
    private const val PNG_GAP = 36

    private sealed class Op
    private data class TextOp(val x: Float, val baseline: Float, val text: String, val paint: Paint) : Op()
    private data class LineOp(
        val x1: Float, val y1: Float, val x2: Float, val y2: Float,
        val thickness: Float, val color: Int,
    ) : Op()
    private data class RectOp(
        val left: Float, val top: Float, val right: Float, val bottom: Float,
        val thickness: Float, val color: Int,
    ) : Op()

    private enum class Style { TITLE, SUBTITLE, INFO, SECTION, BODY, BOLD, SMALL, HEADER, CELL_LABEL, CELL_VALUE, CELL_INLINE_LABEL, CELL_INLINE_VALUE }

    private class Styles {
        val text: Int = Color.rgb(17, 17, 17)
        val muted: Int = Color.rgb(70, 70, 70)
        val rule: Int = Color.rgb(30, 30, 30)
        val lightRule: Int = Color.rgb(150, 150, 150)
        private val paints = mutableMapOf<Style, Paint>()

        fun paint(style: Style): Paint = paints.getOrPut(style) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val (size, bold, color) = when (style) {
                    Style.TITLE -> Triple(20f, true, text)
                    Style.SUBTITLE -> Triple(10.5f, false, muted)
                    Style.INFO -> Triple(10.6f, false, text)
                    Style.SECTION -> Triple(12.4f, true, text)
                    Style.BODY -> Triple(BODY_SIZE, false, text)
                    Style.BOLD -> Triple(BODY_SIZE, true, text)
                    Style.SMALL -> Triple(8.6f, false, muted)
                    Style.HEADER -> Triple(9f, false, muted)
                    Style.CELL_LABEL -> Triple(8.8f, false, muted)
                    Style.CELL_VALUE -> Triple(10.4f, true, text)
                    Style.CELL_INLINE_LABEL -> Triple(9.2f, true, text)
                    Style.CELL_INLINE_VALUE -> Triple(9.2f, false, text)
                }
                textSize = size
                this.color = color
                // 标准病历采用宋体（Android serif 映射到 Noto Serif CJK / 思源宋体）黑色正文
                typeface = Typeface.create("serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
        }
    }

    private class Layout(val doc: MedicalDocument) {
        val styles = Styles()
        val pages = mutableListOf<MutableList<Op>>()
        private var page = mutableListOf<Op>()
        private var y = TOP_FIRST

        fun measure(text: String, style: Style): Float = styles.paint(style).measureText(text)

        private fun baseline(top: Float, lineHeight: Float, style: Style): Float {
            val fm = styles.paint(style).fontMetrics
            val ascent = -fm.ascent
            val descent = fm.descent
            return top + (lineHeight - (ascent + descent)) / 2f + ascent
        }

        private fun addText(x: Float, top: Float, lineHeight: Float, text: String, style: Style) {
            if (text.isEmpty()) return
            page.add(TextOp(x, baseline(top, lineHeight, style), text, styles.paint(style)))
        }

        private fun addLine(x1: Float, y1: Float, x2: Float, y2: Float, thickness: Float, color: Int) {
            page.add(LineOp(x1, y1, x2, y2, thickness, color))
        }

        private fun addRect(left: Float, top: Float, right: Float, bottom: Float, thickness: Float, color: Int) {
            page.add(RectOp(left, top, right, bottom, thickness, color))
        }

        private fun newPage() {
            pages.add(page)
            page = mutableListOf()
            y = TOP_NEXT
        }

        private fun ensure(height: Float) {
            if (y + height > BOTTOM && page.isNotEmpty()) newPage()
        }

        private fun tokenize(text: String): List<String> {
            val tokens = mutableListOf<String>()
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\n') { tokens.add("\n"); i++; continue }
                if (c == ' ' || c == '\t') { tokens.add(" "); i++; continue }
                if (c.code < 128) {
                    var j = i
                    while (j < text.length && text[j].code < 128 && text[j] != ' ' && text[j] != '\t' && text[j] != '\n') j++
                    tokens.add(text.substring(i, j)); i = j
                } else {
                    if (Character.isHighSurrogate(c) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                        tokens.add(text.substring(i, i + 2)); i += 2
                    } else { tokens.add(c.toString()); i++ }
                }
            }
            return tokens
        }

        private fun wrap(text: String, style: Style, firstWidth: Float, restWidth: Float = firstWidth): List<String> {
            val result = mutableListOf<String>()
            val paragraphs = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            for (paragraph in paragraphs) {
                val cur = StringBuilder()
                var curW = 0f
                var firstLine = true
                fun limit(): Float = if (firstLine) firstWidth else restWidth
                fun flush() {
                    result.add(cur.toString().trimEnd())
                    cur.clear()
                    curW = 0f
                    firstLine = false
                }
                fun isClosingPunct(tok: String): Boolean = tok.length == 1 && tok[0] in "，。、；：？！）】》」』”’"
                for (tok in tokenize(paragraph)) {
                    if (tok == "\n") { flush(); continue }
                    val tw = measure(tok, style)
                    if (tok == " ") {
                        if (cur.isEmpty()) continue
                        if (curW + tw > limit()) { flush(); continue }
                        cur.append(' '); curW += tw; continue
                    }
                    // 行首避头点：句读等收尾标点不另起一行
                    if (curW + tw > limit() && cur.isNotEmpty() && !isClosingPunct(tok)) flush()
                    val lim = limit()
                    if (tw > lim) {
                        for (ch in tok) {
                            val cw = measure(ch.toString(), style)
                            if (curW + cw > limit() && cur.isNotEmpty()) flush()
                            cur.append(ch); curW += cw
                        }
                    } else { cur.append(tok); curW += tw }
                }
                result.add(cur.toString().trimEnd())
            }
            if (result.isEmpty()) result.add("")
            return result
        }

        /** 通用段落渲染：首行可带加粗前缀，支持首行缩进、多行分段、行首避头点与分页。 */
        private fun renderParagraph(
            prefix: String,
            text: String,
            baseX: Float,
            width: Float,
            indent: Float,
            gapAfter: Float = 2.5f,
        ) {
            val sourceParas = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            for ((pi, paraText) in sourceParas.withIndex()) {
                val sourcePrefix = if (pi == 0) prefix else ""
                val prefixW = if (sourcePrefix.isNotEmpty()) measure(sourcePrefix, Style.BOLD) else 0f
                val firstWidth = max(60f, width - indent - prefixW)
                val lines = wrap(paraText, Style.BODY, firstWidth, width)
                if (sourcePrefix.isEmpty() && lines.size == 1 && lines[0].isEmpty()) {
                    if (sourceParas.size > 1 && pi != sourceParas.lastIndex) {
                        if (y + LINE_H > BOTTOM) newPage()
                        y += LINE_H
                    }
                    continue
                }
                if (y + LINE_H > BOTTOM) newPage()
                for ((li, line) in lines.withIndex()) {
                    if (y + LINE_H > BOTTOM) newPage()
                    if (li == 0) {
                        if (sourcePrefix.isNotEmpty()) addText(baseX + indent, y, LINE_H, sourcePrefix, Style.BOLD)
                        addText(baseX + indent + prefixW, y, LINE_H, line, Style.BODY)
                    } else {
                        val restX = if (baseX == LEFT && indent > 0f) LEFT else baseX
                        addText(restX, y, LINE_H, line, Style.BODY)
                    }
                    y += LINE_H
                }
            }
            y += gapAfter
        }

        private fun renderInfoGrid(rows: List<Pair<String, String>>) {
            val available = CONTENT_W - INFO_GAP
            val leftW = available * 0.46f
            val rightW = available - leftW
            val rightX = LEFT + leftW + INFO_GAP
            for ((leftText, rightText) in rows) {
                val leftLines = wrap(leftText, Style.INFO, leftW)
                val rightLines = wrap(rightText, Style.INFO, rightW)
                val rowLines = max(leftLines.size, rightLines.size)
                val rowH = rowLines * INFO_H
                if (y + rowH > BOTTOM) newPage()
                for (i in 0 until rowLines) {
                    val ly = y + i * INFO_H
                    if (i < leftLines.size) addText(LEFT, ly, INFO_H, leftLines[i], Style.INFO)
                    if (i < rightLines.size) addText(rightX, ly, INFO_H, rightLines[i], Style.INFO)
                }
                y += rowH
            }
            // 基本信息两栏之间与下方不加分割线（保持简洁无框样式）
            y += 10f
        }

        private fun renderVitals(rows: List<List<Pair<String, String>>>) {
            val colW = CONTENT_W / MedicalDocumentBuilder.VITALS_COLUMNS
            if (y + 4f + rows.size * VITALS_ROW_H > BOTTOM) newPage() else y += 4f
            for (row in rows) {
                if (y + VITALS_ROW_H > BOTTOM) newPage()
                val top = y
                var x = LEFT
                for (i in 0 until MedicalDocumentBuilder.VITALS_COLUMNS) {
                    val cell = row.getOrNull(i) ?: ("" to "")
                    // 无框 4 栏：每格按「加粗标签：数值」行内排版（如 体温（T）：36.5℃）
                    if (cell.first.isNotEmpty()) {
                        val label = cell.first + "："
                        val value = cell.second
                        addText(x + 2f, top, VITALS_ROW_H, label, Style.CELL_INLINE_LABEL)
                        addText(x + 2f + measure(label, Style.CELL_INLINE_LABEL), top, VITALS_ROW_H, value, Style.CELL_INLINE_VALUE)
                    }
                    x += colW
                }
                y += VITALS_ROW_H
            }
            y += 6f
        }

        fun build() {
            val blocks = doc.blocks
            var i = 0
            while (i < blocks.size) {
                when (val block = blocks[i]) {
                    is DocBlock.Title -> {
                        val tw = measure(block.title, Style.TITLE)
                        addText((PAGE_W - tw) / 2f, y, 28f, block.title, Style.TITLE)
                        y += 30f
                        if (block.subtitle.isNotBlank()) {
                            val sw = measure(block.subtitle, Style.SUBTITLE)
                            addText((PAGE_W - sw) / 2f, y, 15f, block.subtitle, Style.SUBTITLE)
                            y += 16f
                        }
                        addLine(LEFT, y + 1f, PAGE_W - RIGHT, y + 1f, 1.1f, styles.rule)
                        addLine(LEFT, y + 4.2f, PAGE_W - RIGHT, y + 4.2f, 0.4f, styles.rule)
                        y += 14f
                    }
                    is DocBlock.InfoGrid -> renderInfoGrid(block.rows)
                    is DocBlock.Section -> {
                        // 居中章节标题（体格检查 / 专科情况 / 辅助检查）
                        if (y + 48f > BOTTOM) newPage() else y += 8f
                        val tw = measure(block.title, Style.SECTION)
                        addText((PAGE_W - tw) / 2f, y, 21f, block.title, Style.SECTION)
                        y += 24f
                    }
                    is DocBlock.Inline -> renderParagraph(block.title + "：", block.text, LEFT, CONTENT_W, 0f)
                    is DocBlock.Para -> renderParagraph(block.prefix, block.text, LEFT, CONTENT_W, FIRST_INDENT)
                    is DocBlock.Right -> renderParagraph(block.prefix + "：", block.text, RIGHT_X, RIGHT_W, 0f)
                    is DocBlock.Vitals -> renderVitals(block.rows)
                    is DocBlock.Spacer -> {
                        if (y + block.height + 46f > BOTTOM) newPage() else y += block.height
                    }
                    is DocBlock.Sign -> {
                        // 医师签名与日期：整体位于页面右侧，块内左对齐，且两行不拆页
                        if (i == 0 || blocks[i - 1] !is DocBlock.Sign) ensure(46f) else ensure(20f)
                        addText(RIGHT_X, y, LINE_H, block.text, Style.BODY)
                        y += 20f
                    }
                }
                i++
            }
            pages.add(page)
            if (pages.isEmpty()) pages.add(mutableListOf())
        }

        fun drawPage(canvas: Canvas, pageIndex: Int) {
            val ops = pages[pageIndex]
            for (op in ops) {
                when (op) {
                    is LineOp -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = op.color; strokeWidth = op.thickness; style = Paint.Style.STROKE
                        }
                        canvas.drawLine(op.x1, op.y1, op.x2, op.y2, p)
                    }
                    is RectOp -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = op.color; strokeWidth = op.thickness; style = Paint.Style.STROKE
                        }
                        canvas.drawRect(op.left, op.top, op.right, op.bottom, p)
                    }
                    is TextOp -> canvas.drawText(op.text, op.x, op.baseline, op.paint)
                }
            }
            // Running header on continuation pages
            if (pageIndex > 0) {
                val header = styles.paint(Style.HEADER)
                canvas.drawText("入 院 记 录", LEFT, 34f, header)
                val right = "姓名：${doc.patientName}"
                canvas.drawText(right, PAGE_W - RIGHT - header.measureText(right), 34f, header)
                val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = styles.muted; strokeWidth = 0.5f }
                canvas.drawLine(LEFT, 42f, PAGE_W - RIGHT, 42f, hp)
            }
            // Footer: centered page number only
            val footer = styles.paint(Style.SMALL)
            val pageText = "第 ${pageIndex + 1} 页 / 共 ${pages.size} 页"
            canvas.drawText(pageText, (PAGE_W - footer.measureText(pageText)) / 2f, PAGE_H - 36f, footer)
        }
    }

    private fun layoutOf(doc: MedicalDocument): Layout = Layout(doc).also { it.build() }

    /** Multi-page A4 PDF (vector text, resolution-independent). */
    fun renderPdf(doc: MedicalDocument): ByteArray {
        val layout = layoutOf(doc)
        val pdf = PdfDocument()
        try {
            for (i in layout.pages.indices) {
                val info = PdfDocument.PageInfo.Builder(595, 842, i + 1).create()
                val page = pdf.startPage(info)
                page.canvas.drawColor(Color.WHITE)
                layout.drawPage(page.canvas, i)
                pdf.finishPage(page)
            }
            val out = ByteArrayOutputStream()
            pdf.writeTo(out)
            return out.toByteArray()
        } finally {
            pdf.close()
        }
    }

    private fun renderPngScaled(layout: Layout, dpi: Float, gap: Int): ByteArray {
        val scale = dpi / 72f
        val pw = ceil(PAGE_W * scale).toInt()
        val ph = ceil(PAGE_H * scale).toInt()
        val totalH = layout.pages.size * ph + (layout.pages.size - 1) * gap
        val bitmap = Bitmap.createBitmap(pw, totalH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(229, 231, 235))
            for (i in layout.pages.indices) {
                canvas.save()
                canvas.translate(0f, (i * (ph + gap)).toFloat())
                canvas.clipRect(0f, 0f, pw.toFloat(), ph.toFloat())
                canvas.drawColor(Color.WHITE)
                canvas.scale(scale, scale)
                layout.drawPage(canvas, i)
                canvas.restore()
            }
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    /** All pages stacked vertically as one long PNG (300 dpi by default, falls back to 200 dpi if memory is tight). */
    fun renderPng(doc: MedicalDocument): ByteArray {
        val layout = layoutOf(doc)
        return try {
            renderPngScaled(layout, PNG_DPI, PNG_GAP)
        } catch (_: OutOfMemoryError) {
            renderPngScaled(layout, 200f, 24)
        }
    }

    /** Lower-resolution preview PNG (144 dpi) for on-screen preview without large memory use. */
    fun renderPreviewPng(doc: MedicalDocument, dpi: Float = 144f): ByteArray =
        renderPngScaled(layoutOf(doc), dpi, 16)

    fun pageCount(doc: MedicalDocument): Int = layoutOf(doc).pages.size
}
