package app.easycase.core

import kotlinx.serialization.Serializable
import java.time.LocalDate

/**
 * AI usage statistics (counts/lengths/durations only; never stores prompts, replies or keys).
 * Each installation owns one [AiUsageDevice] entry (device snapshot) and caches peer entries pulled
 * from cloud `ai-usage.json`; [AiUsage.summarize] aggregates local + synced peer devices.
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

/** Per-device usage snapshot uploaded to / merged from cloud `ai-usage.json`. */
@Serializable
data class AiUsageDevice(
    val id: String = "",
    val name: String = "",
    val platform: String = "", // windows | android
    val updatedAt: String = "",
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

/** Cloud `ai-usage.json`: list of per-device snapshots (each device only updates its own entry). */
@Serializable
data class AiUsageSyncEnvelope(
    val kind: String = AiUsage.KIND_AI_USAGE,
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val devices: List<AiUsageDevice> = emptyList(),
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
    // Local device identity + per-device snapshots (local entry mirrors the local totals above; others are synced peers).
    val deviceId: String = "",
    val deviceName: String = "",
    val platform: String = "",
    val devices: Map<String, AiUsageDevice> = emptyMap(),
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

data class AiDeviceSummary(
    val id: String,
    val name: String,
    val platform: String,
    val platformLabel: String,
    val isLocal: Boolean,
    val calls: Long,
    val successCalls: Long,
    val failedCalls: Long,
    val inputChars: Long,
    val outputChars: Long,
    val durationMs: Long,
    val suggestions: Long,
    val applied: Long,
    val updatedAt: String,
    val lastActiveDate: String,
)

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
    val devices: List<AiDeviceSummary> = emptyList(),
)

object AiUsage {
    const val KIND_AI_USAGE = "easycase.ai-usage"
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

    fun platformLabel(platform: String): String = when (platform.trim().lowercase()) {
        "windows" -> "Windows"
        "android" -> "Android"
        "ios" -> "iOS"
        "macos" -> "macOS"
        else -> "其他设备"
    }

    fun deviceDisplayName(name: String, platform: String): String {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) return trimmed.take(40)
        return when (platform.trim().lowercase()) {
            "windows" -> "Windows 设备"
            "android" -> "Android 设备"
            else -> "未知设备"
        }
    }

    fun deviceKey(doc: AiUsageDoc): String = doc.deviceId.trim().ifEmpty { "local" }

    /** Snapshot of this installation's local totals for cloud sync / device breakdown. */
    fun localDevice(doc: AiUsageDoc, updatedAt: String = ""): AiUsageDevice {
        val key = deviceKey(doc)
        val platform = doc.platform.trim().lowercase()
        return AiUsageDevice(
            id = key,
            name = deviceDisplayName(doc.deviceName, platform),
            platform = platform,
            updatedAt = updatedAt.ifBlank { doc.devices[key]?.updatedAt.orEmpty() },
            totalCalls = doc.totalCalls,
            successCalls = doc.successCalls,
            failedCalls = doc.failedCalls,
            totalInputChars = doc.totalInputChars,
            totalOutputChars = doc.totalOutputChars,
            totalDurationMs = doc.totalDurationMs,
            totalSuggestions = doc.totalSuggestions,
            totalApplied = doc.totalApplied,
            modeUsage = doc.modeUsage,
            templateUsage = doc.templateUsage,
            dailyCounts = doc.dailyCounts,
        )
    }

    private fun withLocalEntry(doc: AiUsageDoc, updatedAt: String): AiUsageDoc {
        val key = deviceKey(doc)
        val peers = doc.devices.filterKeys { it.isNotBlank() && it != key && it != "local" }
        return doc.copy(devices = peers + (key to localDevice(doc, updatedAt)))
    }

    /**
     * Sets/refreshes the stable local device identity (id/name/platform) and migrates legacy local stats
     * into the device snapshot map without changing local totals.
     */
    fun ensureDevice(doc: AiUsageDoc, deviceId: String, deviceName: String, platform: String, nowIso: String): AiUsageDoc {
        val id = deviceId.trim()
        if (id.isEmpty()) return doc
        val oldId = doc.deviceId.trim()
        val base = doc.copy(
            deviceId = id,
            deviceName = deviceName.trim().take(60),
            platform = platform.trim().lowercase(),
        )
        val existingTimestamp = base.devices[id]?.updatedAt?.trim().orEmpty()
        val stamp = existingTimestamp.ifBlank { nowIso }
        val peers = base.devices.filterKeys { it.isNotBlank() && it != "local" && it != id && it != oldId }
        val local = localDevice(base, stamp)
        return base.copy(devices = (peers + (id to local)).toSortedMap())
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
        timestampIso: String = "",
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
        val next = doc.copy(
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
        return withLocalEntry(next, timestampIso.ifBlank { RecordEngine.nowIso() })
    }

    fun recordApplied(doc: AiUsageDoc, count: Int, timestampIso: String = ""): AiUsageDoc {
        if (count <= 0) return doc
        val next = doc.copy(totalApplied = doc.totalApplied + count)
        return withLocalEntry(next, timestampIso.ifBlank { RecordEngine.nowIso() })
    }

    /**
     * Merges cloud device snapshots with local state for sync:
     * - this installation's entry always comes from its own local totals (the local device is authoritative for itself);
     * - peer entries keep the newer `updatedAt` between local cache and cloud.
     */
    fun mergeForSync(doc: AiUsageDoc, remoteDevices: List<AiUsageDevice>, nowIso: String): AiUsageDoc {
        val localId = deviceKey(doc)
        val merged = linkedMapOf<String, AiUsageDevice>()
        for ((key, device) in doc.devices) {
            if (key.isBlank() || key == "local" || key == localId || device == null) continue
            merged[key] = device
        }
        for (remote in remoteDevices) {
            if (remote.id.isBlank() || remote.id == "local" || remote.id == localId) continue
            val old = merged[remote.id]
            if (old == null || remote.updatedAt >= old.updatedAt) merged[remote.id] = remote
        }
        val localStamp = doc.devices[localId]?.updatedAt?.trim().orEmpty().ifBlank { nowIso }
        merged[localId] = localDevice(doc, localStamp)
        return doc.copy(devices = merged.toSortedMap())
    }

    fun summarize(doc: AiUsageDoc, today: LocalDate = LocalDate.now(), days: Int = 14): AiUsageSummary {
        val localKey = deviceKey(doc)
        val localEntry = localDevice(doc)
        val devices = mutableListOf(localEntry)
        val seen = mutableSetOf(localKey)
        for ((key, device) in doc.devices) {
            if (key.isBlank() || key == "local" || key == localKey || device == null) continue
            if (!seen.add(device.id.ifBlank { key })) continue
            devices.add(
                device.copy(
                    id = device.id.ifBlank { key },
                    name = deviceDisplayName(device.name, device.platform),
                    platform = device.platform.trim().lowercase(),
                )
            )
        }

        var totalCalls = 0L
        var successCalls = 0L
        var failedCalls = 0L
        var totalInputChars = 0L
        var totalOutputChars = 0L
        var totalDurationMs = 0L
        var totalSuggestions = 0L
        var totalApplied = 0L
        val aggregateModes = linkedMapOf<String, AiModeUsage>()
        val aggregateTemplates = linkedMapOf<String, Long>()
        val aggregateDaily = linkedMapOf<String, Long>()
        for (d in devices) {
            totalCalls += d.totalCalls
            successCalls += d.successCalls
            failedCalls += d.failedCalls
            totalInputChars += d.totalInputChars
            totalOutputChars += d.totalOutputChars
            totalDurationMs += d.totalDurationMs
            totalSuggestions += d.totalSuggestions
            totalApplied += d.totalApplied
            for ((key, m) in d.modeUsage) {
                val old = aggregateModes[key] ?: AiModeUsage()
                aggregateModes[key] = old.copy(
                    calls = old.calls + m.calls,
                    success = old.success + m.success,
                    failed = old.failed + m.failed,
                    inputChars = old.inputChars + m.inputChars,
                    outputChars = old.outputChars + m.outputChars,
                    durationMs = old.durationMs + m.durationMs,
                    suggestions = old.suggestions + m.suggestions,
                )
            }
            for ((name, count) in d.templateUsage) {
                aggregateTemplates[name] = (aggregateTemplates[name] ?: 0L) + count
            }
            for ((date, count) in d.dailyCounts) {
                aggregateDaily[date] = (aggregateDaily[date] ?: 0L) + count
            }
        }

        val known = ALL_MODES.toSet()
        val modeKeys = (ALL_MODES + aggregateModes.keys.filter { it !in known }).distinct()
        val modes = modeKeys.mapNotNull { key ->
            val m = aggregateModes[key] ?: return@mapNotNull null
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
            AiDaySummary(d.toString(), "${d.monthValue}/${d.dayOfMonth}", aggregateDaily[d.toString()] ?: 0L)
        }
        val templates = aggregateTemplates.entries
            .filter { it.value > 0 }
            .map { AiTemplateSummary(it.key, it.value) }
            .sortedByDescending { it.calls }
        val hitRate = if (totalCalls > 0) successCalls.toDouble() / totalCalls else 0.0
        val adoptionRate = if (totalSuggestions > 0) totalApplied.toDouble() / totalSuggestions else 0.0
        val ioRatio = if (totalInputChars > 0) totalOutputChars.toDouble() / totalInputChars else 0.0
        val avgMs = if (totalCalls > 0) totalDurationMs / totalCalls else 0L

        val deviceSummaries = devices.map { d ->
            AiDeviceSummary(
                id = d.id,
                name = deviceDisplayName(d.name, d.platform),
                platform = d.platform,
                platformLabel = platformLabel(d.platform),
                isLocal = d.id == localKey,
                calls = d.totalCalls,
                successCalls = d.successCalls,
                failedCalls = d.failedCalls,
                inputChars = d.totalInputChars,
                outputChars = d.totalOutputChars,
                durationMs = d.totalDurationMs,
                suggestions = d.totalSuggestions,
                applied = d.totalApplied,
                updatedAt = d.updatedAt,
                lastActiveDate = d.dailyCounts.keys.filter { it.isNotBlank() }.maxOrNull().orEmpty(),
            )
        }.sortedWith(
            compareByDescending<AiDeviceSummary> { it.calls }
                .thenByDescending { it.isLocal }
                .thenByDescending { it.lastActiveDate }
                .thenBy { it.name }
        )

        return AiUsageSummary(
            totalCalls = totalCalls,
            successCalls = successCalls,
            failedCalls = failedCalls,
            hitRate = hitRate,
            totalInputChars = totalInputChars,
            totalOutputChars = totalOutputChars,
            outputInputRatio = ioRatio,
            avgDurationMs = avgMs,
            totalDurationMs = totalDurationMs,
            totalSuggestions = totalSuggestions,
            totalApplied = totalApplied,
            adoptionRate = adoptionRate,
            modes = modes,
            daily = daily,
            templates = templates,
            devices = deviceSummaries,
        )
    }
}
