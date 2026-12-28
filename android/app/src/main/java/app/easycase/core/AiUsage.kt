package app.easycase.core

import kotlinx.serialization.Serializable
import java.time.LocalDate

/**
 * Local-only AI usage statistics (counts/lengths/durations only; never stores prompts, replies or keys).
 * Mirrored by Windows `Core/AiUsage.cs` and covered by unit tests on both platforms.
 */
@Serializable
data class AiModeUsage(
    val calls: Long = 0,
    val success: Long = 0,
    val failed: Long = 0,
    val inputChars: Long = 0,
    val outputChars: Long = 0,
    val durationMs: Long = 0,
    val suggestions: Long = 0,
)

@Serializable
data class AiUsageDoc(
    val totalCalls: Long = 0,
    val successCalls: Long = 0,
    val failedCalls: Long = 0,
    val totalInputChars: Long = 0,
    val totalOutputChars: Long = 0,
    val totalDurationMs: Long = 0,
    val totalSuggestions: Long = 0,
    val totalApplied: Long = 0,
    val modeUsage: Map<String, AiModeUsage> = emptyMap(),
    val templateUsage: Map<String, Long> = emptyMap(),
    val dailyCounts: Map<String, Long> = emptyMap(),
)

data class AiModeSummary(
    val mode: String,
    val label: String,
    val calls: Long,
    val success: Long,
    val failed: Long,
    val inputChars: Long,
    val outputChars: Long,
    val durationMs: Long,
)

data class AiDaySummary(val date: String, val label: String, val count: Long)

data class AiTemplateSummary(val name: String, val calls: Long)

data class AiUsageSummary(
    val totalCalls: Long,
    val successCalls: Long,
    val failedCalls: Long,
    val hitRate: Double,
    val totalInputChars: Long,
    val totalOutputChars: Long,
    val outputInputRatio: Double,
    val avgDurationMs: Long,
    val totalDurationMs: Long,
    val totalSuggestions: Long,
    val totalApplied: Long,
    val adoptionRate: Double,
    val modes: List<AiModeSummary>,
    val daily: List<AiDaySummary>,
    val templates: List<AiTemplateSummary>,
)

object AiUsage {
    const val MODE_REVIEW = "review"
    const val MODE_COMPLETE = "complete"
    const val MODE_POLISH = "polish"
    const val MODE_CHAT = "chat"
    const val MODE_OCR_ORGANIZE = "ocr"
    const val MODE_CONSULT = "consult"
    const val MODE_TEST = "test"
    const val MODE_OCR_ONLINE = "ocr_online"
    const val MODE_VOICE_ONLINE = "voice_online"

    val ALL_MODES = listOf(
        MODE_REVIEW, MODE_COMPLETE, MODE_POLISH, MODE_CHAT, MODE_OCR_ORGANIZE,
        MODE_CONSULT, MODE_TEST, MODE_OCR_ONLINE, MODE_VOICE_ONLINE,
    )

    fun modeLabel(mode: String): String = when (mode) {
        MODE_REVIEW -> "审核病历"
        MODE_COMPLETE -> "补全空白"
        MODE_POLISH -> "润色文字"
        MODE_CHAT -> "病历问答"
        MODE_OCR_ORGANIZE -> "拍照识病整理"
        MODE_CONSULT -> "智能问诊"
        MODE_TEST -> "连接测试"
        MODE_OCR_ONLINE -> "在线 AI OCR"
        MODE_VOICE_ONLINE -> "在线语音转写"
        else -> mode.ifBlank { "其他" }
    }

    fun record(
        doc: AiUsageDoc,
        mode: String,
        templateName: String = "",
        inputChars: Int = 0,
        outputChars: Int = 0,
        success: Boolean = true,
        durationMs: Long = 0L,
        suggestions: Int = 0,
        dateKey: String = LocalDate.now().toString(),
    ): AiUsageDoc {
        val key = mode.ifBlank { "other" }
        val inChars = inputChars.coerceAtLeast(0).toLong()
        val outChars = outputChars.coerceAtLeast(0).toLong()
        val dur = durationMs.coerceAtLeast(0L)
        val sug = suggestions.coerceAtLeast(0).toLong()
        val old = doc.modeUsage[key] ?: AiModeUsage()
        val nextMode = old.copy(
            calls = old.calls + 1,
            success = old.success + if (success) 1 else 0,
            failed = old.failed + if (success) 0 else 1,
            inputChars = old.inputChars + inChars,
            outputChars = old.outputChars + outChars,
            durationMs = old.durationMs + dur,
            suggestions = old.suggestions + sug,
        )
        val trimmedTemplate = templateName.trim()
        val templates = if (trimmedTemplate.isEmpty()) doc.templateUsage
        else doc.templateUsage + (trimmedTemplate to (doc.templateUsage[trimmedTemplate] ?: 0L) + 1L)
        val daily = doc.dailyCounts + (dateKey to (doc.dailyCounts[dateKey] ?: 0L) + 1L)
        return doc.copy(
            totalCalls = doc.totalCalls + 1,
            successCalls = doc.successCalls + if (success) 1 else 0,
            failedCalls = doc.failedCalls + if (success) 0 else 1,
            totalInputChars = doc.totalInputChars + inChars,
            totalOutputChars = doc.totalOutputChars + outChars,
            totalDurationMs = doc.totalDurationMs + dur,
            totalSuggestions = doc.totalSuggestions + sug,
            modeUsage = doc.modeUsage + (key to nextMode),
            templateUsage = templates,
            dailyCounts = daily,
        )
    }

    fun recordApplied(doc: AiUsageDoc, count: Int): AiUsageDoc =
        if (count <= 0) doc else doc.copy(totalApplied = doc.totalApplied + count)

    fun summarize(doc: AiUsageDoc, today: LocalDate = LocalDate.now(), days: Int = 14): AiUsageSummary {
        val known = ALL_MODES.toSet()
        val modeKeys = (ALL_MODES + doc.modeUsage.keys.filter { it !in known }).distinct()
        val modes = modeKeys.mapNotNull { key ->
            val m = doc.modeUsage[key] ?: return@mapNotNull null
            if (m.calls <= 0) null else AiModeSummary(
                mode = key,
                label = modeLabel(key),
                calls = m.calls,
                success = m.success,
                failed = m.failed,
                inputChars = m.inputChars,
                outputChars = m.outputChars,
                durationMs = m.durationMs,
            )
        }.sortedByDescending { it.calls }
        val span = days.coerceIn(1, 90)
        val daily = (span - 1 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            AiDaySummary(d.toString(), "${d.monthValue}/${d.dayOfMonth}", doc.dailyCounts[d.toString()] ?: 0L)
        }
        val templates = doc.templateUsage.entries
            .filter { it.value > 0 }
            .map { AiTemplateSummary(it.key, it.value) }
            .sortedByDescending { it.calls }
        val hitRate = if (doc.totalCalls > 0) doc.successCalls.toDouble() / doc.totalCalls else 0.0
        val adoptionRate = if (doc.totalSuggestions > 0) doc.totalApplied.toDouble() / doc.totalSuggestions else 0.0
        val ioRatio = if (doc.totalInputChars > 0) doc.totalOutputChars.toDouble() / doc.totalInputChars else 0.0
        val avgMs = if (doc.totalCalls > 0) doc.totalDurationMs / doc.totalCalls else 0L
        return AiUsageSummary(
            totalCalls = doc.totalCalls,
            successCalls = doc.successCalls,
            failedCalls = doc.failedCalls,
            hitRate = hitRate,
            totalInputChars = doc.totalInputChars,
            totalOutputChars = doc.totalOutputChars,
            outputInputRatio = ioRatio,
            avgDurationMs = avgMs,
            totalDurationMs = doc.totalDurationMs,
            totalSuggestions = doc.totalSuggestions,
            totalApplied = doc.totalApplied,
            adoptionRate = adoptionRate,
            modes = modes,
            daily = daily,
            templates = templates,
        )
    }
}
