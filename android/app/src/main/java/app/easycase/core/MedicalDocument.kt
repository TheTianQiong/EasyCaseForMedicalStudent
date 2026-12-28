package app.easycase.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.SectionDef
import app.easycase.data.Template
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// Structured blocks for the printable standard 入院记录 layout (A4)
// ---------------------------------------------------------------------------

sealed class DocBlock {
    data class Title(val title: String, val subtitle: String) : DocBlock()
    data class Info(val text: String) : DocBlock()
    data class Section(val title: String) : DocBlock()
    data class Para(val prefix: String, val text: String) : DocBlock()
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
    private fun orDash(s: String?): String = if (s.isNullOrBlank()) "—" else s.trim()

    private fun formatDate(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return "____年__月__日"
        val m = Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(.*)$""").matchEntire(s) ?: return s
        val (y, mo, d, rest) = m.destructured
        return "${y}年${mo}月${d}日${rest}"
    }

    fun vitalsLines(section: SectionDef, record: CaseRecord): List<String> {
        val fields = section.fields.associateBy { it.id }
        val v = record.values
        fun value(id: String): String = v[id]?.trim().orEmpty().ifEmpty { "—" }
        val core = mutableListOf<String>()
        fields["vitals.temp"]?.let { core.add("T ${value("vitals.temp")}${it.unit}") }
        fields["vitals.pulse"]?.let { core.add("P ${value("vitals.pulse")}${it.unit}") }
        fields["vitals.resp"]?.let { core.add("R ${value("vitals.resp")}${it.unit}") }
        if (fields.containsKey("vitals.sbp") || fields.containsKey("vitals.dbp")) {
            val unit = fields["vitals.sbp"]?.unit ?: fields["vitals.dbp"]?.unit ?: "mmHg"
            core.add("BP ${value("vitals.sbp")}/${value("vitals.dbp")}$unit")
        }
        fields["vitals.spo2"]?.let { core.add("SpO₂ ${value("vitals.spo2")}${it.unit}") }

        val others = mutableListOf<String>()
        for (field in section.fields) {
            if (field.id in setOf("vitals.temp", "vitals.pulse", "vitals.resp", "vitals.sbp", "vitals.dbp", "vitals.spo2")) continue
            val value = RecordEngine.computedValue(field, v)
            if (value.isEmpty()) continue
            val label = field.label.removeSuffix("（自动计算）")
            others.add("$label $value" + field.unit)
        }
        val lines = mutableListOf<String>()
        if (core.isEmpty() && others.isEmpty()) {
            lines.add("（未填写）")
            return lines
        }
        if (core.isNotEmpty()) lines.add(core.joinToString("  "))
        if (others.isNotEmpty()) lines.add(others.joinToString("  "))
        return lines
    }

    private fun applicable(section: SectionDef, p: app.easycase.data.PatientInfo) =
        section.fields.filter { RecordEngine.isApplicable(it, p) && it.type != "computed" }

    private fun valueOf(record: CaseRecord, id: String): String = record.values[id].orEmpty().trim()

    private fun addPlainOrLabeled(
        blocks: MutableList<DocBlock>,
        title: String,
        section: SectionDef,
        record: CaseRecord,
        p: app.easycase.data.PatientInfo,
    ) {
        val rows = applicable(section, p).map { it to valueOf(record, it.id) }
            .filter { (f, v) -> v.isNotEmpty() || f.required }
        if (rows.isEmpty()) return
        blocks.add(DocBlock.Section(title))
        if (rows.size == 1) {
            blocks.add(DocBlock.Para("", rows[0].second.ifEmpty { "（未填写）" }))
        } else {
            for ((f, v) in rows) blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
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
        val deptParts = listOf(p.institution.trim(), p.ward.trim(), p.bedNo.trim())
            .filter { it.isNotEmpty() }
        blocks.add(DocBlock.Info("姓　　名：${orDash(p.name)}    性　　别：$gender    年　　龄：${orDash(age)}    民　　族：${orDash(p.ethnicity)}"))
        blocks.add(DocBlock.Info("婚　　姻：${orDash(p.maritalStatus)}    出 生 地：${orDash(p.birthPlace)}    职　　业：${orDash(p.occupation)}"))
        blocks.add(DocBlock.Info("入院日期：${formatDate(p.admissionDate)}    记录日期：${formatDate(p.recordDate)}"))
        blocks.add(DocBlock.Info("病史陈述者：${orDash(p.source)}（可靠程度：${orDash(p.reliability)}）"))
        blocks.add(DocBlock.Info("现 住 址：${orDash(p.address)}"))
        if (deptParts.isNotEmpty() || p.recorder.trim().isNotEmpty()) {
            blocks.add(DocBlock.Info("科室/病区/床号：${orDash(deptParts.joinToString(" "))}    记录者：${orDash(p.recorder)}"))
        }

        val byId = template.sections.associateBy { it.id }

        // 主诉
        byId["chief"]?.let { addPlainOrLabeled(blocks, "主诉", it, record, p) }

        // 现病史（并将各科室专科问诊 *_focus 作为补充段落归入现病史）
        val focusSections = template.sections.filter { it.id.endsWith("_focus") }
        val hpiSection = byId["hpi"]
        if (hpiSection != null || focusSections.isNotEmpty()) {
            blocks.add(DocBlock.Section("现病史"))
            if (hpiSection != null) {
                val rows = applicable(hpiSection, p).map { it to valueOf(record, it.id) }
                    .filter { (f, v) -> v.isNotEmpty() || f.required }
                if (rows.isEmpty()) {
                    blocks.add(DocBlock.Para("", "（未填写）"))
                } else if (rows.size == 1) {
                    blocks.add(DocBlock.Para("", rows[0].second.ifEmpty { "（未填写）" }))
                } else {
                    for ((f, v) in rows) blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
                }
            } else {
                blocks.add(DocBlock.Para("", "（未填写）"))
            }
            for (sec in focusSections) {
                for (f in applicable(sec, p)) {
                    val v = valueOf(record, f.id)
                    if (v.isEmpty() && !f.required) continue
                    blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
                }
            }
        }

        // 既往史、个人史、婚育史/月经史、家族史及儿科等标准病史章节
        val specialIds = setOf("chief", "hpi", "vitals", "pe", "aux", "diagnosis", "plan")
        for (sec in template.sections) {
            if (sec.id in specialIds || sec.id.endsWith("_focus") || sec.id.endsWith("_exam") || sec.id.startsWith("custom.")) continue
            if (sec.id == "repro") {
                val fields = applicable(sec, p)
                if (fields.isEmpty()) continue
                val marital = fields.firstOrNull { it.id == "repro.marital" } ?: fields.firstOrNull()
                val menstrual = fields.firstOrNull { it.id == "repro.menstrual" }
                val mv = marital?.let { valueOf(record, it.id) }.orEmpty()
                if (marital != null && (mv.isNotEmpty() || marital.required)) {
                    blocks.add(DocBlock.Section("婚育史"))
                    blocks.add(DocBlock.Para("", mv.ifEmpty { "（未填写）" }))
                }
                if (p.gender == "female" && menstrual != null) {
                    val fv = valueOf(record, menstrual.id)
                    if (fv.isNotEmpty() || menstrual.required) {
                        blocks.add(DocBlock.Section("月经史"))
                        blocks.add(DocBlock.Para("", fv.ifEmpty { "（未填写）" }))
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
            addPlainOrLabeled(blocks, title, sec, record, p)
        }

        // 体格检查：生命体征 + 系统体格检查合并为一个标准章节
        val vitalsSection = byId["vitals"]
        val peSection = byId["pe"]
        val peRows = if (peSection != null) {
            applicable(peSection, p).map { it to valueOf(record, it.id) }
                .filter { (f, v) -> v.isNotEmpty() || f.required }
        } else emptyList()
        if (vitalsSection != null || peRows.isNotEmpty()) {
            blocks.add(DocBlock.Section("体格检查"))
            if (vitalsSection != null) {
                vitalsLines(vitalsSection, record).forEach { blocks.add(DocBlock.Para("", it)) }
            }
            for ((f, v) in peRows) blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
        }

        // 专科情况：汇总各科室 *_exam 章节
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

        // 辅助检查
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

        // 诊断：初步诊断 / 诊断依据 / 鉴别诊断
        byId["diagnosis"]?.let { sec ->
            val fields = applicable(sec, p)
            val byField = fields.associateBy { it.id }
            val known = setOf("diag.primary", "diag.basis", "diag.differential")
            val primary = byField["diag.primary"]
            if (primary != null) {
                val v = valueOf(record, primary.id)
                if (v.isNotEmpty() || primary.required) {
                    blocks.add(DocBlock.Section("初步诊断"))
                    blocks.add(DocBlock.Para("", v.ifEmpty { "（未填写）" }))
                }
            }
            val basis = byField["diag.basis"]
            if (basis != null) {
                val v = valueOf(record, basis.id)
                if (v.isNotEmpty() || basis.required) {
                    blocks.add(DocBlock.Section("诊断依据"))
                    blocks.add(DocBlock.Para("", v.ifEmpty { "（未填写）" }))
                }
            }
            val diff = byField["diag.differential"]
            if (diff != null) {
                val v = valueOf(record, diff.id)
                if (v.isNotEmpty() || diff.required) {
                    blocks.add(DocBlock.Section("鉴别诊断"))
                    blocks.add(DocBlock.Para("", v.ifEmpty { "（未填写）" }))
                }
            }
            for (f in fields.filter { it.id !in known }) {
                val v = valueOf(record, f.id)
                if (v.isEmpty() && !f.required) continue
                blocks.add(DocBlock.Section(f.label.ifBlank { "诊断" }))
                blocks.add(DocBlock.Para("", v.ifEmpty { "（未填写）" }))
            }
        }

        // 诊疗计划
        byId["plan"]?.let { sec ->
            val rows = applicable(sec, p).map { it to valueOf(record, it.id) }
                .filter { (f, v) -> v.isNotEmpty() || f.required }
            if (rows.isNotEmpty()) {
                blocks.add(DocBlock.Section("诊疗计划"))
                if (rows.size == 1) {
                    blocks.add(DocBlock.Para("", rows[0].second.ifEmpty { "（未填写）" }))
                } else {
                    for ((f, v) in rows) blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
                }
            }
        }

        // 自定义模块（用户模板扩展，如案例摘要、学习收获、带教点评等）
        for (sec in template.sections.filter { it.id.startsWith("custom.") }) {
            val rows = applicable(sec, p).map { it to valueOf(record, it.id) }
                .filter { (f, v) -> v.isNotEmpty() || f.required }
            if (rows.isEmpty()) continue
            blocks.add(DocBlock.Section(sec.title.ifBlank { "自定义模块" }))
            if (rows.size == 1) {
                blocks.add(DocBlock.Para("", rows[0].second.ifEmpty { "（未填写）" }))
            } else {
                for ((f, v) in rows) blocks.add(DocBlock.Para("${f.label}：", v.ifEmpty { "（未填写）" }))
            }
        }

        blocks.add(DocBlock.Spacer(18f))
        blocks.add(DocBlock.Sign("医师签名：" + p.recorder.trim().ifEmpty { "________________" }))
        blocks.add(DocBlock.Sign("日期：" + formatDate(p.recordDate)))
        return MedicalDocument(patientName, template.name, template.accent, blocks)
    }
}

// ---------------------------------------------------------------------------
// Android renderer: multi-page A4 PDF (PdfDocument) + long PNG image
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
    private const val PNG_DPI = 300f
    private const val PNG_GAP = 36

    private sealed class Op
    private data class TextOp(val x: Float, val baseline: Float, val text: String, val paint: Paint) : Op()
    private data class RuleOp(val x1: Float, val x2: Float, val y: Float, val thickness: Float, val color: Int) : Op()

    private enum class Style { TITLE, SUBTITLE, INFO, SECTION, BODY, BOLD, SMALL, HEADER }

    private class Styles {
        val text: Int = Color.rgb(17, 17, 17)
        val muted: Int = Color.rgb(70, 70, 70)
        val rule: Int = Color.rgb(30, 30, 30)
        private val paints = mutableMapOf<Style, Paint>()

        fun paint(style: Style): Paint = paints.getOrPut(style) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val (size, bold, color) = when (style) {
                    Style.TITLE -> Triple(20f, true, text)
                    Style.SUBTITLE -> Triple(10.5f, false, muted)
                    Style.INFO -> Triple(10.6f, false, text)
                    Style.SECTION -> Triple(11.6f, true, text)
                    Style.BODY -> Triple(BODY_SIZE, false, text)
                    Style.BOLD -> Triple(BODY_SIZE, true, text)
                    Style.SMALL -> Triple(8.6f, false, muted)
                    Style.HEADER -> Triple(9f, false, muted)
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

        private fun addRule(x1: Float, yPos: Float, x2: Float, thickness: Float, color: Int) {
            page.add(RuleOp(x1, x2, yPos, thickness, color))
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
                        // 标准病历标题下方双横线（黑色）
                        addRule(LEFT, y + 1f, PAGE_W - RIGHT, 1.1f, styles.rule)
                        addRule(LEFT, y + 4.2f, PAGE_W - RIGHT, 0.4f, styles.rule)
                        y += 16f
                    }
                    is DocBlock.Info -> {
                        for (line in wrap(block.text, Style.INFO, CONTENT_W)) {
                            ensure(16.4f)
                            addText(LEFT, y, 16.8f, line, Style.INFO)
                            y += 16.8f
                        }
                        val nextIsInfo = i + 1 < blocks.size && blocks[i + 1] is DocBlock.Info
                        if (!nextIsInfo) y += 8f
                    }
                    is DocBlock.Section -> {
                        if (y + 48f > BOTTOM) newPage() else y += 5f
                        addText(LEFT, y, 19.5f, block.title, Style.SECTION)
                        y += 20.5f
                    }
                    is DocBlock.Para -> {
                        val sourceParas = block.text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
                        for ((pi, paraText) in sourceParas.withIndex()) {
                            val prefix = if (pi == 0) block.prefix else ""
                            val prefixW = if (prefix.isNotEmpty()) measure(prefix, Style.BOLD) else 0f
                            val firstWidth = max(60f, CONTENT_W - FIRST_INDENT - prefixW)
                            val lines = wrap(paraText, Style.BODY, firstWidth, CONTENT_W)
                            if (prefix.isEmpty() && lines.size == 1 && lines[0].isEmpty()) {
                                // 保留多行内容中的空行，单个空段落则跳过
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
                                    if (prefix.isNotEmpty()) addText(LEFT + FIRST_INDENT, y, LINE_H, prefix, Style.BOLD)
                                    addText(LEFT + FIRST_INDENT + prefixW, y, LINE_H, line, Style.BODY)
                                } else {
                                    addText(LEFT, y, LINE_H, line, Style.BODY)
                                }
                                y += LINE_H
                            }
                        }
                        y += 2.5f
                    }
                    is DocBlock.Spacer -> {
                        if (y + block.height + 44f > BOTTOM) newPage() else y += block.height
                    }
                    is DocBlock.Sign -> {
                        // Keep the physician signature and date together on the same page.
                        if (i == 0 || blocks[i - 1] !is DocBlock.Sign) ensure(46f) else ensure(20f)
                        val w = measure(block.text, Style.BODY)
                        addText(PAGE_W - RIGHT - w, y, 18.4f, block.text, Style.BODY)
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
                    is RuleOp -> {
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = op.color; strokeWidth = op.thickness; style = Paint.Style.STROKE }
                        canvas.drawLine(op.x1, op.y, op.x2, op.y, p)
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
            // Footer: centered page number only (standard record layout, no branding)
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

    fun pageCount(doc: MedicalDocument): Int = layoutOf(doc).pages.size
}
