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
            others.add("$label $value" + if (field.unit.isNotBlank()) " ${field.unit}" else "")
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

    fun build(record: CaseRecord, template: Template, catalog: Catalog): MedicalDocument {
        val p = record.patient
        val patientName = p.name.trim().ifEmpty { "未命名患者" }
        val blocks = mutableListOf<DocBlock>()
        blocks.add(DocBlock.Title("入 院 记 录", template.name))

        val gender = catalog.patientFields.genders.firstOrNull { it.code == p.gender }?.label ?: "—"
        val unit = catalog.patientFields.ageUnits.firstOrNull { it.code == p.ageUnit }?.label ?: ""
        val age = (p.age.trim() + unit).trim()
        val deptParts = listOf(p.institution.trim(), p.ward.trim(), p.bedNo.trim()).filter { it.isNotEmpty() }
        blocks.add(DocBlock.Info("姓名：${orDash(p.name)}    性别：$gender    年龄：${orDash(age)}    婚姻：${orDash(p.maritalStatus)}"))
        blocks.add(DocBlock.Info("职业：${orDash(p.occupation)}    出生地：${orDash(p.birthPlace)}"))
        blocks.add(DocBlock.Info("现住址：${orDash(p.address)}"))
        blocks.add(DocBlock.Info("入院日期：${orDash(p.admissionDate)}    记录日期：${orDash(p.recordDate)}    病史陈述者：${orDash(p.source)}（${orDash(p.reliability)}）"))
        blocks.add(DocBlock.Info("科室/病区/床号：${orDash(deptParts.joinToString(" "))}    记录者：${orDash(p.recorder)}"))

        for (section in template.sections) {
            if (section.id == "vitals") {
                blocks.add(DocBlock.Section("生命体征"))
                vitalsLines(section, record).forEach { blocks.add(DocBlock.Para("", it)) }
                continue
            }
            val fields = section.fields.filter { RecordEngine.isApplicable(it, p) && it.type != "computed" }
            if (fields.isEmpty()) continue
            val sectionTitle = if (section.id == "repro" && p.gender != "female") "婚育史" else section.title
            if (fields.size == 1) {
                val f = fields[0]
                val value = record.values[f.id].orEmpty().trim()
                val title = when (section.id) {
                    "chief" -> "主诉"
                    "hpi" -> "现病史"
                    "aux" -> "辅助检查"
                    "repro" -> sectionTitle
                    else -> section.title
                }
                blocks.add(DocBlock.Section(title))
                blocks.add(DocBlock.Para("", value.ifEmpty { "（未填写）" }))
            } else {
                val lines = mutableListOf<Pair<String, String>>()
                for (f in fields) {
                    val value = record.values[f.id].orEmpty().trim()
                    if (value.isEmpty() && !f.required) continue
                    lines.add(f.label to value.ifEmpty { "（未填写）" })
                }
                if (lines.isEmpty()) continue
                blocks.add(DocBlock.Section(sectionTitle))
                for ((label, value) in lines) blocks.add(DocBlock.Para("$label：", value))
            }
        }
        blocks.add(DocBlock.Spacer(18f))
        blocks.add(DocBlock.Sign("记录者签名：" + p.recorder.trim().ifEmpty { "________________" }))
        blocks.add(DocBlock.Sign("日期：" + p.recordDate.trim().ifEmpty { "________________" }))
        return MedicalDocument(patientName, template.name, template.accent, blocks)
    }
}

// ---------------------------------------------------------------------------
// Android renderer: multi-page A4 PDF (PdfDocument) + long PNG image
// ---------------------------------------------------------------------------

object MedicalDocumentRenderer {
    private const val PAGE_W = 595.28f
    private const val PAGE_H = 841.89f
    private const val LEFT = 54f
    private const val RIGHT = 54f
    private const val CONTENT_W = PAGE_W - LEFT - RIGHT
    private const val TOP_FIRST = 54f
    private const val TOP_NEXT = 56f
    private const val BOTTOM = 786f
    private const val LINE_H = 16.9f
    private const val PNG_SCALE = 2.0f
    private const val PNG_GAP = 24

    private sealed class Op
    private data class TextOp(val x: Float, val baseline: Float, val text: String, val paint: Paint) : Op()
    private data class RuleOp(val x1: Float, val x2: Float, val y: Float, val thickness: Float, val color: Int) : Op()

    private enum class Style { TITLE, SUBTITLE, INFO, SECTION, BODY, BOLD, SMALL, HEADER }

    private class Styles(accentHex: String) {
        val accent: Int = try { Color.parseColor(accentHex) } catch (_: Exception) { Color.rgb(15, 118, 110) }
        val accentSoft: Int = Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent))
        val text: Int = Color.rgb(17, 24, 39)
        val muted: Int = Color.rgb(107, 114, 128)
        val rule: Int = Color.rgb(209, 213, 219)
        private val paints = mutableMapOf<Style, Paint>()

        fun paint(style: Style): Paint = paints.getOrPut(style) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val (size, bold, color) = when (style) {
                    Style.TITLE -> Triple(21f, true, accent)
                    Style.SUBTITLE -> Triple(10.5f, false, muted)
                    Style.INFO -> Triple(10.2f, false, text)
                    Style.SECTION -> Triple(12.5f, true, accent)
                    Style.BODY -> Triple(10.5f, false, text)
                    Style.BOLD -> Triple(10.5f, true, text)
                    Style.SMALL -> Triple(8f, false, muted)
                    Style.HEADER -> Triple(8.5f, false, muted)
                }
                textSize = size
                this.color = color
                typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
        }
    }

    private class Layout(val doc: MedicalDocument) {
        val styles = Styles(doc.accentHex)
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

        private fun wrap(text: String, style: Style, width: Float): List<String> {
            val result = mutableListOf<String>()
            val paragraphs = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            for (paragraph in paragraphs) {
                val cur = StringBuilder()
                var curW = 0f
                for (tok in tokenize(paragraph)) {
                    if (tok == "\n") { result.add(cur.toString().trimEnd()); cur.clear(); curW = 0f; continue }
                    val tw = measure(tok, style)
                    if (tok == " ") {
                        if (cur.isEmpty()) continue
                        if (curW + tw > width) { result.add(cur.toString().trimEnd()); cur.clear(); curW = 0f; continue }
                        cur.append(' '); curW += tw; continue
                    }
                    if (curW + tw > width && cur.isNotEmpty()) {
                        result.add(cur.toString().trimEnd()); cur.clear(); curW = 0f
                    }
                    if (tw > width) {
                        for (ch in tok) {
                            val cw = measure(ch.toString(), style)
                            if (curW + cw > width && cur.isNotEmpty()) { result.add(cur.toString()); cur.clear(); curW = 0f }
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
                        addText((PAGE_W - tw) / 2f, y, 29f, block.title, Style.TITLE)
                        y += 31f
                        val sw = measure(block.subtitle, Style.SUBTITLE)
                        addText((PAGE_W - sw) / 2f, y, 15f, block.subtitle, Style.SUBTITLE)
                        y += 16f
                        addRule(LEFT, y + 1f, PAGE_W - RIGHT, 1.25f, styles.accent)
                        addRule(LEFT, y + 4.2f, PAGE_W - RIGHT, 0.45f, styles.accentSoft)
                        y += 16f
                    }
                    is DocBlock.Info -> {
                        for (line in wrap(block.text, Style.INFO, CONTENT_W)) {
                            ensure(15.8f)
                            addText(LEFT, y, 16.2f, line, Style.INFO)
                            y += 16.4f
                        }
                        val nextIsInfo = i + 1 < blocks.size && blocks[i + 1] is DocBlock.Info
                        if (!nextIsInfo) {
                            y += 3f
                            addRule(LEFT, y, PAGE_W - RIGHT, 0.6f, styles.rule)
                            y += 13f
                        }
                    }
                    is DocBlock.Section -> {
                        if (y + 62f > BOTTOM) newPage() else y += 8f
                        addText(LEFT, y, 20f, block.title, Style.SECTION)
                        y += 21f
                        addRule(LEFT, y, PAGE_W - RIGHT, 0.7f, styles.accentSoft)
                        y += 9f
                    }
                    is DocBlock.Para -> {
                        val indent = if (block.prefix.isEmpty()) 21f else 0f
                        val prefixW = if (block.prefix.isNotEmpty()) measure(block.prefix, Style.BOLD) else 0f
                        val wrapWidth = max(40f, CONTENT_W - indent - prefixW)
                        val lines = wrap(block.text, Style.BODY, wrapWidth)
                        if (block.prefix.isEmpty() && lines.size == 1 && lines[0].isEmpty()) { i++; continue }
                        if (y + LINE_H > BOTTOM) newPage()
                        for ((li, line) in lines.withIndex()) {
                            if (y + LINE_H > BOTTOM) newPage()
                            val hasPrefix = li == 0 && block.prefix.isNotEmpty()
                            if (hasPrefix) addText(LEFT + indent, y, LINE_H, block.prefix, Style.BOLD)
                            val x = LEFT + indent + if (hasPrefix) prefixW else 0f
                            addText(x, y, LINE_H, line, Style.BODY)
                            y += LINE_H
                        }
                        y += 3f
                    }
                    is DocBlock.Spacer -> {
                        y += block.height
                        if (y + 22f > BOTTOM) newPage()
                    }
                    is DocBlock.Sign -> {
                        // Keep the record-keeper signature and date together on the same page.
                        if (i == 0 || blocks[i - 1] !is DocBlock.Sign) ensure(40f) else ensure(19f)
                        val w = measure(block.text, Style.BODY)
                        addText(PAGE_W - RIGHT - w, y, 16f, block.text, Style.BODY)
                        y += 17.5f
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
                canvas.drawText("入 院 记 录 · ${doc.templateName}", LEFT, 34f, header)
                val right = "姓名：${doc.patientName}"
                canvas.drawText(right, PAGE_W - RIGHT - header.measureText(right), 34f, header)
                val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = styles.rule; strokeWidth = 0.6f }
                canvas.drawLine(LEFT, 43f, PAGE_W - RIGHT, 43f, hp)
            }
            // Footer
            val footer = styles.paint(Style.SMALL)
            val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = styles.rule; strokeWidth = 0.6f }
            canvas.drawLine(LEFT, PAGE_H - 50f, PAGE_W - RIGHT, PAGE_H - 50f, fp)
            canvas.drawText("易病历 EasyCase 导出 · 仅供教学与病历书写训练", LEFT, PAGE_H - 36f, footer)
            val pageText = "第 ${pageIndex + 1} 页 / 共 ${pages.size} 页"
            canvas.drawText(pageText, PAGE_W - RIGHT - footer.measureText(pageText), PAGE_H - 36f, footer)
        }
    }

    private fun layoutOf(doc: MedicalDocument): Layout = Layout(doc).also { it.build() }

    /** Multi-page A4 PDF. */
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

    /** All pages stacked vertically as one PNG long image (2x = 144 dpi equivalent). */
    fun renderPng(doc: MedicalDocument): ByteArray {
        val layout = layoutOf(doc)
        val pw = ceil(PAGE_W * PNG_SCALE).toInt()
        val ph = ceil(PAGE_H * PNG_SCALE).toInt()
        val totalH = layout.pages.size * ph + (layout.pages.size - 1) * PNG_GAP
        val bitmap = Bitmap.createBitmap(pw, totalH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(229, 231, 235))
            for (i in layout.pages.indices) {
                canvas.save()
                canvas.translate(0f, (i * (ph + PNG_GAP)).toFloat())
                canvas.clipRect(0f, 0f, pw.toFloat(), ph.toFloat())
                canvas.drawColor(Color.WHITE)
                canvas.scale(PNG_SCALE, PNG_SCALE)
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

    fun pageCount(doc: MedicalDocument): Int = layoutOf(doc).pages.size
}
