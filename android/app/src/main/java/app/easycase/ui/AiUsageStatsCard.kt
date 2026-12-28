package app.easycase.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.easycase.core.AiDeviceSummary
import app.easycase.core.AiUsage
import app.easycase.core.AiUsageDoc
import app.easycase.core.AiUsageSummary
import java.time.LocalDate
import java.util.Locale

private val AI_STATS_COLORS = listOf(
    Color(0xFF0F766E),
    Color(0xFF2563EB),
    Color(0xFFD97706),
    Color(0xFF7C3AED),
    Color(0xFFBE123C),
    Color(0xFF15803D),
    Color(0xFF0891B2),
    Color(0xFF64748B),
    Color(0xFFCA8A04),
)

/** AI usage dashboard embedded in 设置 → AI 助手 (bar / line / pie charts + key hit-rate metrics). */
@Composable
fun AiUsageStatsSection(doc: AiUsageDoc) {
    val summary = AiUsage.summarize(doc, LocalDate.now(), 14)
    SettingsCard(
        title = "AI 使用情况统计",
        subtitle = "仅统计次数、字符量与耗时，不保存提问/回复正文；开启「同步 AI 使用统计」后可跨设备汇总",
    ) {
        if (summary.totalCalls == 0L) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "暂无 AI 使用记录。完成一次 AI 审核、补全、润色、病历问答、拍照整理、智能问诊、在线 OCR 或在线语音转写后，会自动统计调用总量、输入/输出字符、请求命中率与建议采纳率。",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            summary.devices.firstOrNull()?.let { device ->
                ChartTitle("使用设备情况")
                DeviceUsageCard(device, totalCalls = 0L, colorIndex = 0)
                Text(
                    "当前设备：${device.name}（${device.platformLabel}）。开启「设置 → 同步与备份 → 同步 AI 使用统计」后，其他设备的用量会汇总显示在这里。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@SettingsCard
        }

        // ----- Key metrics -----
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                "AI 使用总量", "${summary.totalCalls} 次",
                "成功 ${summary.successCalls} · 失败 ${summary.failedCalls}",
                Modifier.weight(1f),
            )
            MetricTile(
                "请求命中率", formatPercent(summary.hitRate),
                "成功请求 / 总调用",
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                "输入字符", formatNum(summary.totalInputChars),
                "累计发送给 AI 的文本字符",
                Modifier.weight(1f),
            )
            MetricTile(
                "输出字符", formatNum(summary.totalOutputChars),
                "输出/输入比 ${String.format(Locale.US, "%.2f", summary.outputInputRatio)}",
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                "建议采纳率", if (summary.totalSuggestions > 0) formatPercent(summary.adoptionRate) else "—",
                "已应用 ${summary.totalApplied} / 生成 ${summary.totalSuggestions}",
                Modifier.weight(1f),
            )
            MetricTile(
                "平均耗时", formatDuration(summary.avgDurationMs),
                "累计 ${formatDuration(summary.totalDurationMs)}",
                Modifier.weight(1f),
            )
        }

        // ----- Bar chart: usage by AI feature -----
        ChartTitle("AI 使用项目统计（柱状图）")
        ModeBarChart(summary)

        // ----- Line chart: last 14 days -----
        ChartTitle("最近 14 天使用趋势（折线图）")
        DailyLineChart(summary)

        // ----- Pie chart: mode share -----
        ChartTitle("各 AI 功能占比（圆饼图）")
        ModePieChart(summary)

        // ----- Template breakdown -----
        if (summary.templates.isNotEmpty()) {
            ChartTitle("按病历模板使用统计")
            val maxTemplate = summary.templates.maxOf { it.calls }.coerceAtLeast(1L)
            summary.templates.take(8).forEachIndexed { idx, item ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        item.name.ifBlank { "未指定模板" },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(110.dp),
                        maxLines = 1,
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(10.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(6.dp)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((item.calls.toFloat() / maxTemplate).coerceIn(0.02f, 1f))
                                .background(AI_STATS_COLORS[idx % AI_STATS_COLORS.size], RoundedCornerShape(6.dp)),
                        )
                    }
                    Text(
                        " ${item.calls} 次",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        // ----- Device breakdown -----
        ChartTitle("使用设备情况（按调用次数，圆饼图）")
        DevicePieChart(summary)
        summary.devices.forEachIndexed { idx, device ->
            DeviceUsageCard(device, totalCalls = summary.totalCalls, colorIndex = idx)
        }
        Text(
            "设备说明：当前共汇总 ${summary.devices.size} 台设备；设备名称、平台、调用次数、字符量与耗时随 ai-usage.json 在开启「同步 AI 使用统计」的设备间同步（不含提问/回复正文或 API Key）。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "统计说明：请求命中率 = 成功调用 / 总调用次数；建议采纳率 = 已应用 AI 修改建议 / AI 生成建议总数；输入/输出字符为请求与回复文本长度（在线 OCR/语音转写以输出识别文字字数计）。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DevicePieChart(summary: AiUsageSummary) {
    val devices = summary.devices
    if (devices.isEmpty()) return
    val total = summary.totalCalls.coerceAtLeast(1L)
    val centerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(modifier = Modifier.size(132.dp)) {
            var start = -90f
            devices.forEachIndexed { idx, d ->
                val sweep = (d.calls.toFloat() / total) * 360f
                if (sweep > 0f) {
                    drawArc(
                        color = AI_STATS_COLORS[idx % AI_STATS_COLORS.size],
                        startAngle = start,
                        sweepAngle = sweep,
                        useCenter = true,
                    )
                    start += sweep
                }
            }
            drawCircle(color = centerColor, radius = size.minDimension * 0.22f)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            devices.forEachIndexed { idx, d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(AI_STATS_COLORS[idx % AI_STATS_COLORS.size], CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${d.name}${if (d.isLocal) "（本机）" else ""}  ${d.calls} 次 (${formatPercent(d.calls.toDouble() / total)})",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceUsageCard(device: AiDeviceSummary, totalCalls: Long, colorIndex: Int) {
    val color = AI_STATS_COLORS[colorIndex % AI_STATS_COLORS.size]
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(10.dp).background(color, RoundedCornerShape(5.dp)))
                Text(device.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                if (device.isLocal) StatusBadge("本机", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                StatusBadge(device.platformLabel, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
            }
            val share = if (totalCalls > 0) formatPercent(device.calls.toDouble() / totalCalls) else "0.0%"
            Text(
                "调用 ${device.calls} 次（占比 $share）· 成功 ${device.successCalls} · 失败 ${device.failedCalls}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "输入 ${formatNum(device.inputChars)} 字符 · 输出 ${formatNum(device.outputChars)} 字符 · 累计耗时 ${formatDuration(device.durationMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (device.suggestions > 0L) {
                Text(
                    "AI 建议：生成 ${device.suggestions} 条 · 采纳 ${device.applied} 条（${formatPercent(device.applied.toDouble() / device.suggestions)}）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "最近使用：${device.lastActiveDate.ifBlank { "—" }} · 最近同步：${formatDeviceTimestamp(device.updatedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatDeviceTimestamp(iso: String): String {
    val raw = iso.trim()
    if (raw.isEmpty()) return "尚未同步"
    return raw.take(19).replace('T', ' ') + if (raw.endsWith("Z")) " UTC" else ""
}

@Composable
private fun MetricTile(title: String, value: String, caption: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

@Composable
private fun ChartTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun ModeBarChart(summary: AiUsageSummary) {
    val modes = summary.modes
    if (modes.isEmpty()) return
    val maxCalls = modes.maxOf { it.calls }.coerceAtLeast(1L)
    Row(
        modifier = Modifier.fillMaxWidth().height(150.dp).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        modes.forEachIndexed { idx, m ->
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text("${m.calls}", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(20.dp)
                        .height((88f * (m.calls.toFloat() / maxCalls)).coerceAtLeast(4f).dp)
                        .background(AI_STATS_COLORS[idx % AI_STATS_COLORS.size], RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    m.label,
                    fontSize = 8.5.sp,
                    lineHeight = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun DailyLineChart(summary: AiUsageSummary) {
    val primary = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val maxCount = (summary.daily.maxOfOrNull { it.count } ?: 0L).coerceAtLeast(1L)
    Column(Modifier.fillMaxWidth()) {
        Canvas(modifier = Modifier.fillMaxWidth().height(140.dp).padding(top = 6.dp)) {
            val padX = 10.dp.toPx()
            val padY = 10.dp.toPx()
            val w = size.width - padX * 2
            val h = size.height - padY * 2
            for (level in 0..2) {
                val gy = padY + h * level / 2f
                drawLine(grid, Offset(padX, gy), Offset(padX + w, gy), strokeWidth = 1.dp.toPx())
            }
            val points = summary.daily
            if (points.isNotEmpty()) {
                val stepX = if (points.size > 1) w / (points.size - 1) else 0f
                val offsets = points.mapIndexed { i, d ->
                    val x = padX + stepX * i
                    val y = padY + h - h * (d.count.toFloat() / maxCount)
                    Offset(x, y)
                }
                val path = Path().apply {
                    moveTo(offsets.first().x, offsets.first().y)
                    for (i in 1 until offsets.size) lineTo(offsets[i].x, offsets[i].y)
                }
                drawPath(
                    path,
                    color = primary,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                offsets.forEachIndexed { i, p ->
                    val active = points[i].count > 0
                    drawCircle(
                        color = if (active) primary else grid,
                        radius = if (active) 3.2.dp.toPx() else 1.8.dp.toPx(),
                        center = p,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(summary.daily.firstOrNull()?.label.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("最高 ${summary.daily.maxOfOrNull { it.count } ?: 0} 次/日", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(summary.daily.lastOrNull()?.label.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ModePieChart(summary: AiUsageSummary) {
    val modes = summary.modes
    if (modes.isEmpty()) return
    val total = modes.sumOf { it.calls }.coerceAtLeast(1L)
    val centerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(modifier = Modifier.size(132.dp)) {
            var start = -90f
            modes.forEachIndexed { idx, m ->
                val sweep = (m.calls.toFloat() / total) * 360f
                drawArc(
                    color = AI_STATS_COLORS[idx % AI_STATS_COLORS.size],
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = true,
                )
                start += sweep
            }
            // subtle center hole for readability while keeping a pie/donut appearance
            drawCircle(color = centerColor, radius = size.minDimension * 0.22f)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            modes.forEachIndexed { idx, m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(AI_STATS_COLORS[idx % AI_STATS_COLORS.size], CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${m.label}  ${m.calls} 次 (${formatPercent(m.calls.toDouble() / total)})",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun formatPercent(rate: Double): String = String.format(Locale.US, "%.1f%%", rate.coerceIn(0.0, 1.0) * 100.0)

private fun formatNum(value: Long): String = when {
    value >= 1_000_000 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
    value >= 10_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}

private fun formatDuration(ms: Long): String = if (ms >= 60_000) {
    String.format(Locale.US, "%.1f 分钟", ms / 60_000.0)
} else if (ms >= 1000) {
    String.format(Locale.US, "%.1f 秒", ms / 1000.0)
} else {
    "$ms ms"
}

@Suppress("unused")
private fun unusedAiUsageLabel(mode: String): String = AiUsage.modeLabel(mode)
