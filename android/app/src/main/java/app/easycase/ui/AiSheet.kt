@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.easycase.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.easycase.core.AiPrompts
import app.easycase.data.AiPatch
import app.easycase.data.AiReport
import app.easycase.data.CaseRecord
import app.easycase.data.ChatTurn
import app.easycase.data.ReviewIssue
import app.easycase.data.Template

@Composable
fun AiSheet(
    vm: AppViewModel,
    state: AppState,
    template: Template,
    record: CaseRecord,
    localReport: AiReport,
    onDismiss: () -> Unit,
    onJumpToField: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    // Use a bottom-aligned Dialog instead of ModalBottomSheet: complex LazyColumn content inside
    // ModalBottomSheet could bounce/jitter forever when the inner list reached its bottom edge.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f),
            ) {
                AiSheetContent(
                    vm = vm,
                    state = state,
                    template = template,
                    record = record,
                    localReport = localReport,
                    onDismiss = onDismiss,
                    onJumpToField = onJumpToField,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun AiSheetContent(
    vm: AppViewModel,
    state: AppState,
    template: Template,
    record: CaseRecord,
    localReport: AiReport,
    onDismiss: () -> Unit,
    onJumpToField: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var forceLocal by rememberSaveable { mutableStateOf(false) }
    val showingAi = !forceLocal && state.aiReport != null
    val activeReport = if (showingAi) state.aiReport!! else localReport
    val busy = state.aiBusy.isNotEmpty()
    val hasKey = state.apiKey.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("AI 助手", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (state.aiReport != null && !busy) {
                    TextButton(onClick = { vm.dismissAi(); forceLocal = false }) { Text("清除 AI 结果") }
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "关闭") }
            }
            Text(
                "已自动隐去患者姓名、住址、科室病区、床号与记录者；AI 生成内容需核对后使用。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TabRow(
                selectedTabIndex = tab,
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp),
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("审核 · 补全 · 润色") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("病历问答") })
            }
        }

        if (tab == 0) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                FlowRow(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { forceLocal = false; vm.runAi(AiPrompts.MODE_REVIEW) },
                        enabled = !busy && hasKey,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        if (state.aiBusy == AiPrompts.MODE_REVIEW) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("审核病历")
                    }
                    FilledTonalButton(
                        onClick = { forceLocal = false; vm.runAi(AiPrompts.MODE_COMPLETE) },
                        enabled = !busy && hasKey,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        if (state.aiBusy == AiPrompts.MODE_COMPLETE) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("补全空白")
                    }
                    OutlinedButton(
                        onClick = { forceLocal = false; vm.runAi(AiPrompts.MODE_POLISH) },
                        enabled = !busy && hasKey,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        if (state.aiBusy == AiPrompts.MODE_POLISH) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("润色文字")
                    }
                    if (state.aiReport != null && !busy) {
                        TextButton(onClick = { forceLocal = !forceLocal }) {
                            Text(if (forceLocal) "查看 AI 结果" else "查看自动检查")
                        }
                    }
                }
                if (!hasKey) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "尚未配置 AI 服务，仍可使用下方「自动检查」。",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onOpenSettings) { Text("去设置 AI") }
                        }
                    }
                }
                if (state.aiError.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CriticalContainer(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        Text(
                            state.aiError,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = CriticalColor(),
                        )
                    }
                }
                if (busy) {
                    val busyText = when (state.aiBusy) {
                        AiPrompts.MODE_REVIEW -> "AI 正在审核病历，请稍候…"
                        AiPrompts.MODE_COMPLETE -> "AI 正在补全空白项，请稍候…"
                        AiPrompts.MODE_POLISH -> "AI 正在润色已填写内容，请稍候…"
                        AiPrompts.MODE_OCR -> "AI 正在整理识别文字并完善病历，请稍候…"
                        else -> "处理中…"
                    }
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LinearProgressIndicator(modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text(busyText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            ReportPane(
                report = activeReport,
                isAi = showingAi,
                stale = showingAi && state.aiStale,
                onJumpToField = onJumpToField,
                onApplyPatch = { vm.applyPatch(it); forceLocal = false },
                onApplyAll = { vm.applyAllPatches(); forceLocal = false },
                onRunReview = { forceLocal = false; vm.runAi(AiPrompts.MODE_REVIEW) },
                modifier = Modifier.weight(1f),
            )
        } else {
            ChatPane(
                vm = vm,
                state = state,
                onOpenSettings = onOpenSettings,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Report pane
// ---------------------------------------------------------------------------

@Composable
private fun ReportPane(
    report: AiReport,
    isAi: Boolean,
    stale: Boolean,
    onJumpToField: (String) -> Unit,
    onApplyPatch: (String) -> Unit,
    onApplyAll: () -> Unit,
    onRunReview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmAll by remember { mutableStateOf(false) }
    val otherIssues = report.issues.filter { it.severity != "critical" || it.message !in report.redFlags }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header") { ReportHeader(report, isAi) }
        if (stale) {
            item(key = "stale") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ) {
                    Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "病历在 AI 分析后有修改，当前结果可能已过期。",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRunReview) { Text("重新审核") }
                    }
                }
            }
        }
        if (report.redFlags.isNotEmpty()) {
            item(key = "redflags") { RedFlagsCard(report.redFlags) }
        }
        if (report.patches.isNotEmpty()) {
            item(key = "patches-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AI 修改建议（${report.patches.size}）", style = MaterialTheme.typography.titleMedium)
                        Text("应用只会修改对应字段，随后请逐项核对", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { confirmAll = true }) { Text("全部应用") }
                }
            }
            items(report.patches, key = { "patch-${it.fieldId}" }) { patch ->
                PatchCard(patch, onApply = { onApplyPatch(patch.fieldId) })
            }
        }
        if (otherIssues.isNotEmpty()) {
            item(key = "issues-header") {
                Text(
                    "问题与建议（${otherIssues.size}）",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            itemsIndexed(otherIssues, key = { idx, _ -> "issue-$idx" }) { _, issue ->
                IssueCard(issue, onClick = { if (issue.fieldId.isNotBlank()) onJumpToField(issue.fieldId) })
            }
        }
        if (isAi && report.mode == AiPrompts.MODE_REVIEW && otherIssues.isEmpty() && report.redFlags.isEmpty() && report.patches.isEmpty()) {
            item(key = "no-issues") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SuccessColor().copy(alpha = 0.1f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "AI 未提出额外问题。" + if (report.score <= 0) "模型未返回结构化结果，可查看上方说明或重试。" else "",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (report.mode == AiPrompts.MODE_COMPLETE || report.mode == AiPrompts.MODE_POLISH || report.mode == AiPrompts.MODE_OCR) {
            if (report.patches.isEmpty()) {
                item(key = "no-patches") {
                    EmptyHint("本次没有生成可应用的字段修改建议。")
                }
            }
        }
        if (report.differentials.isNotEmpty()) {
            item(key = "differentials") {
                BulletCard(
                    title = if (isAi) "鉴别诊断思路（AI）" else "鉴别诊断思路（模板）",
                    items = report.differentials,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (report.questions.isNotEmpty()) {
            item(key = "questions") {
                BulletCard(
                    title = if (isAi) "建议追问 / 核实" else "建议追问（问诊清单未确认项）",
                    items = report.questions,
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        item(key = "footer") {
            Text(
                if (isAi) "以上内容由 AI 生成，仅供教学参考，必须由你核实后使用，不替代上级医师决策。"
                else "本地自动检查基于内置规则，不联网、不含生成式 AI 分析；配置 API Key 后可获得更深入的 AI 审核。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("应用全部修改建议？") },
            text = { Text("将用 AI 建议覆盖 ${report.patches.size} 个字段，应用后必须逐项核对并修改为真实内容。是否继续？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = false
                    onApplyAll()
                }) { Text("全部应用") }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ReportHeader(report: AiReport, isAi: Boolean) {
    val isLocal = report.source == "local"
    val title = when {
        isLocal -> "自动检查 · 本地规则"
        report.mode == AiPrompts.MODE_REVIEW -> "AI 审核结果"
        report.mode == AiPrompts.MODE_COMPLETE -> "AI 补全建议"
        report.mode == AiPrompts.MODE_POLISH -> "AI 润色建议"
        report.mode == AiPrompts.MODE_OCR -> "AI 拍照整理建议"
        else -> "AI 结果"
    }
    val showScore = (isLocal || report.mode == AiPrompts.MODE_REVIEW) &&
        !(report.source == "ai" && report.score <= 0 && report.issues.isEmpty())
    val scoreColor = when {
        report.score >= 85 -> SuccessColor()
        report.score >= 70 -> MaterialTheme.colorScheme.primary
        report.score >= 60 -> WarningColor()
        else -> CriticalColor()
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(report.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
            if (showScore) {
                Spacer(Modifier.width(12.dp))
                Surface(shape = CircleShape, color = scoreColor.copy(alpha = 0.16f), modifier = Modifier.size(66.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                report.score.toString(),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = scoreColor,
                            )
                            Text("评分", style = MaterialTheme.typography.labelSmall, color = scoreColor)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RedFlagsCard(redFlags: List<String>) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CriticalContainer(),
        border = BorderStroke(1.dp, CriticalColor().copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Warning, contentDescription = null, tint = CriticalColor(), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("临床警示（${redFlags.size}）", style = MaterialTheme.typography.titleSmall, color = CriticalColor())
            }
            redFlags.forEach { BulletLine(it, MaterialTheme.colorScheme.onSurface) }
        }
    }
}

@Composable
private fun PatchCard(patch: AiPatch, onApply: () -> Unit) {
    val tone = when (patch.confidence) {
        "high" -> SuccessColor()
        "low" -> WarningColor()
        else -> InfoColor()
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${patch.sectionTitle} · ${patch.label}", style = MaterialTheme.typography.titleSmall)
                }
                StatusBadge(confidenceLabel(patch.confidence), tone.copy(alpha = 0.14f), tone)
            }
            if (patch.reason.isNotBlank()) {
                Text("说明：${patch.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    patch.value,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onApply) { Text("应用此建议") }
            }
        }
    }
}

@Composable
private fun IssueCard(issue: ReviewIssue, onClick: () -> Unit) {
    val clickable = issue.fieldId.isNotBlank()
    val shape = RoundedCornerShape(14.dp)
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeverityBadge(issue.severity)
                Spacer(Modifier.weight(1f))
                if (clickable) {
                    Text("点击定位 ›", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(issue.title, style = MaterialTheme.typography.titleSmall)
            if (issue.message.isNotBlank()) {
                Text(issue.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
            if (issue.suggestion.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "建议：${issue.suggestion}",
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
    if (clickable) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth(),
        ) { content() }
    } else {
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth(),
        ) { content() }
    }
}

@Composable
private fun BulletCard(title: String, items: List<String>, tint: Color) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tint, fontWeight = FontWeight.SemiBold)
            items.forEach { BulletLine(it) }
        }
    }
}

// ---------------------------------------------------------------------------
// Chat pane
// ---------------------------------------------------------------------------

@Composable
private fun ChatPane(vm: AppViewModel, state: AppState, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val chat = state.aiChat
    val busy = state.aiBusy == "chat"
    val hasKey = state.apiKey.isNotBlank()

    LaunchedEffect(chat.size, busy) {
        if (chat.isNotEmpty()) {
            val target = chat.size - 1 + if (busy) 1 else 0
            runCatching { listState.animateScrollToItem(target) }
        }
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (chat.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("问问 AI 带教助手", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (hasKey) "AI 能看到当前病历（已隐去身份）和模板质控要点，不会直接修改病历。"
                    else "配置 AI 服务后即可提问。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!hasKey) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("尚未配置 AI 服务 API Key。", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = onOpenSettings) { Text("去设置 AI") }
                        }
                    }
                } else {
                    listOf(
                        "这份病历目前最需要补充什么？",
                        "现病史的书写还有哪些问题？",
                        "诊断依据是否充分？应如何鉴别？",
                        "下一步还应该追问患者哪些问题？",
                    ).forEach { suggestion ->
                        Surface(
                            onClick = { vm.sendChat(suggestion) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(suggestion, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(chat) { _, turn -> ChatBubble(turn) }
                if (busy) item(key = "loading") { ChatBubble(ChatTurn("assistant", ""), loading = true) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (!busy) TextButton(onClick = { vm.clearChat() }) { Text("清空对话") }
            }
        }

        if (busy) {
            LinearProgressIndicator(modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("输入追问，例如：还需要补充哪些阴性症状？") },
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
                enabled = !busy && hasKey,
            )
            Button(
                onClick = {
                    val q = input.trim()
                    if (q.isNotEmpty() && !busy) {
                        vm.sendChat(q)
                        input = ""
                    }
                },
                enabled = input.isNotBlank() && !busy && hasKey,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(52.dp),
            ) {
                Icon(Icons.Rounded.Send, contentDescription = "发送")
            }
        }
    }
}

@Composable
private fun ChatBubble(turn: ChatTurn, loading: Boolean = false) {
    val isUser = turn.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = if (isUser) RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp)
            else RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 16.dp),
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            if (loading) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("正在思考…", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Text(
                    turn.content,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
