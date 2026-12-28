package app.easycase.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.easycase.core.OnlineDiff
import app.easycase.core.OnlineRecordItem
import app.easycase.core.OnlineRecordsLogic

private val ONLINE_LOCAL_COLOR = Color(0xFF2563EB)
private val ONLINE_CLOUD_COLOR = Color(0xFFD97706)
private val ONLINE_SAME_COLOR = Color(0xFF15803D)
private val ONLINE_DIFF_COLOR = Color(0xFFBE123C)

private data class OnlineConfirm(
    val title: String,
    val text: String,
    val confirmLabel: String,
    val action: () -> Unit,
)

private fun formatOnlineTime(iso: String): String {
    val raw = iso.trim()
    if (raw.isEmpty()) return "（时间未知）"
    return raw.take(19).replace('T', ' ') + if (raw.endsWith("Z") || raw.contains("+")) " UTC" else ""
}

/**
 * 同步与备份 → 在线病历管理：比较本机与云端 records.json/deleted.json，图表区分仅本地/仅云端/
 * 一致/不一致，显示最近修改时间（不一致时同时显示本地与云端时间），支持上传、拉取、删除。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlineRecordsSection(vm: AppViewModel, state: AppState) {
    val configured = state.syncConfig.provider == "webdav" || state.syncConfig.provider == "s3"
    var confirm by remember { mutableStateOf<OnlineConfirm?>(null) }

    LaunchedEffect(state.syncConfig.provider) {
        if (configured && !state.onlineLoaded && !state.onlineBusy) vm.refreshOnline()
    }

    SettingsCard(
        title = "在线病历管理",
        subtitle = "查看本机与云端的病历存档差异，按需上传、拉取或删除",
    ) {
        Text(
            "读取云端 records.json 与 deleted.json，与本机病历逐份对比：区分仅本地、仅云端、本地云端一致与本地云端不一致；每份病历显示最近一次修改时间，两端不一致时同时显示本地与云端修改时间。上传会用本机版本覆盖云端副本；拉取会用云端版本覆盖本机副本；删除会同时清理本机与云端并写入删除记录（其他设备同步后也不会恢复）。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!configured) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "请先在上面选择并保存同步方式（WebDAV 或 S3 兼容存储），保存后即可加载在线病历列表。",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.refreshOnline() },
                    enabled = !state.onlineBusy,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (state.onlineBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("处理中…")
                    } else {
                        Text(if (state.onlineLoaded) "刷新在线病历" else "加载在线病历")
                    }
                }
                Text(
                    if (state.onlineLoaded) "共 ${state.onlineDiff.total} 份病历" else "尚未加载",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.onlineMessage.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = SuccessColor().copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
                    Text(state.onlineMessage, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = SuccessColor())
                }
            }
            if (state.onlineError.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                    Text(state.onlineError, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = CriticalColor())
                }
            }
            if (state.onlineLoaded) {
                OnlineDistributionChart(state.onlineDiff)
                val items = state.onlineDiff.items
                if (items.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "本机与云端均没有病历。",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items.forEach { item ->
                        OnlineRecordRow(
                            item = item,
                            busy = state.onlineBusy,
                            onUpload = {
                                if (item.hasCloud) {
                                    confirm = OnlineConfirm(
                                        "上传并覆盖云端副本？",
                                        "云端已存在这份病历且与本机不一致（云端修改：${formatOnlineTime(item.cloudUpdatedAt)}）。上传后云端将更新为本机版本（本地修改：${formatOnlineTime(item.localUpdatedAt)}）。",
                                        "覆盖云端",
                                    ) { vm.uploadOnlineRecord(item.id) }
                                } else {
                                    vm.uploadOnlineRecord(item.id)
                                }
                            },
                            onPull = {
                                if (item.hasLocal) {
                                    confirm = OnlineConfirm(
                                        "拉取并覆盖本机副本？",
                                        "本机已存在这份病历且与云端不一致（本地修改：${formatOnlineTime(item.localUpdatedAt)}）。拉取后本机将更新为云端版本（云端修改：${formatOnlineTime(item.cloudUpdatedAt)}）。",
                                        "覆盖本机",
                                    ) { vm.pullOnlineRecord(item.id) }
                                } else {
                                    vm.pullOnlineRecord(item.id)
                                }
                            },
                            onDelete = {
                                val detail = when {
                                    item.hasLocal && item.hasCloud -> "将从本机与云端同时删除该病历，并写入相同的删除记录；其他设备同步后也会清理，不会再次下载。"
                                    item.hasCloud -> "将从云端删除该病历存档，并写入删除记录；本机当前没有这份病历。"
                                    else -> "将删除本机病历，并写入删除记录；云端当前没有这份病历。"
                                }
                                confirm = OnlineConfirm("删除这份病历？", detail, "删除") { vm.deleteOnlineRecord(item.id) }
                            },
                        )
                    }
                }
            }
        }
    }

    confirm?.let { pending ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(pending.title) },
            text = { Text(pending.text) },
            confirmButton = {
                TextButton(onClick = {
                    val action = pending.action
                    confirm = null
                    action()
                }) { Text(pending.confirmLabel, color = if (pending.confirmLabel == "删除") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineDistributionChart(diff: OnlineDiff) {
    val total = diff.total
    val buckets = listOf(
        Triple("仅本地", diff.localOnly, ONLINE_LOCAL_COLOR),
        Triple("仅云端", diff.cloudOnly, ONLINE_CLOUD_COLOR),
        Triple("两端一致", diff.same, ONLINE_SAME_COLOR),
        Triple("两端不一致", diff.different, ONLINE_DIFF_COLOR),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("病历分布图（按存在位置与差异）", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.size(128.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(128.dp)) {
                    val stroke = 24.dp.toPx()
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    val topLeft = Offset(inset, inset)
                    if (total <= 0) {
                        drawArc(
                            color = Color(0xFF94A3B8).copy(alpha = 0.35f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke),
                        )
                    } else {
                        var start = -90f
                        buckets.forEach { (_, count, color) ->
                            if (count <= 0) return@forEach
                            val sweep = count.toFloat() / total.toFloat() * 360f
                            drawArc(
                                color = color,
                                startAngle = start,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = stroke),
                            )
                            start += sweep
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$total", style = MaterialTheme.typography.titleLarge)
                    Text("份病历", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                buckets.forEach { (label, count, color) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(5.dp)))
                        Text(
                            "$label：$count 份" + if (total > 0) "（${"%.0f".format(count * 100.0 / total)}%）" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OnlineLegendChip("仅本地", diff.localOnly, ONLINE_LOCAL_COLOR)
            OnlineLegendChip("仅云端", diff.cloudOnly, ONLINE_CLOUD_COLOR)
            OnlineLegendChip("一致", diff.same, ONLINE_SAME_COLOR)
            OnlineLegendChip("不一致", diff.different, ONLINE_DIFF_COLOR)
        }
        Text(
            "“仅本地”未上传云端；“仅云端”本机没有存档；“一致”两端修改时间相同；“不一致”两端修改时间不同（下方均会同时显示本地与云端时间）。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OnlineLegendChip(label: String, count: Int, color: Color) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
    ) {
        Text(
            "$label $count",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineRecordRow(
    item: OnlineRecordItem,
    busy: Boolean,
    onUpload: () -> Unit,
    onPull: () -> Unit,
    onDelete: () -> Unit,
) {
    val color = when (item.status) {
        OnlineRecordsLogic.LOCAL_ONLY -> ONLINE_LOCAL_COLOR
        OnlineRecordsLogic.CLOUD_ONLY -> ONLINE_CLOUD_COLOR
        OnlineRecordsLogic.SAME -> ONLINE_SAME_COLOR
        else -> ONLINE_DIFF_COLOR
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    item.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(item.statusLabel, color.copy(alpha = 0.14f), color)
            }
            when (item.status) {
                OnlineRecordsLogic.LOCAL_ONLY -> Text(
                    "最近修改（本地）：${formatOnlineTime(item.localUpdatedAt)} · 云端无存档",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OnlineRecordsLogic.CLOUD_ONLY -> Text(
                    "最近修改（云端）：${formatOnlineTime(item.cloudUpdatedAt)} · 本机无存档",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OnlineRecordsLogic.SAME -> Text(
                    "最近修改：${formatOnlineTime(item.localUpdatedAt)}（本地与云端一致）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        "最近修改（本地）：${formatOnlineTime(item.localUpdatedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "最近修改（云端）：${formatOnlineTime(item.cloudUpdatedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.hasLocal && item.status != OnlineRecordsLogic.SAME) {
                    OutlinedButton(onClick = onUpload, enabled = !busy, shape = RoundedCornerShape(10.dp)) { Text("上传") }
                }
                if (item.hasCloud && item.status != OnlineRecordsLogic.SAME) {
                    OutlinedButton(onClick = onPull, enabled = !busy, shape = RoundedCornerShape(10.dp)) { Text("拉取") }
                }
                OutlinedButton(onClick = onDelete, enabled = !busy, shape = RoundedCornerShape(10.dp)) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
