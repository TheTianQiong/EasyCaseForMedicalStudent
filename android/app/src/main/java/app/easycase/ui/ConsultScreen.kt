package app.easycase.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import app.easycase.core.ConsultLog
import app.easycase.core.ConsultTargets
import app.easycase.core.appendDictation
import app.easycase.data.ConsultOption

/**
 * Dedicated AI guided consultation page: one question at a time across HPI, specialist inquiry and
 * history sections (现病史/专科问诊/既往史/个人史/婚育史/家族史等), with live editable per-field drafts.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConsultScreen(vm: AppViewModel, state: AppState) {
    val record = state.current
    val template = record?.let { vm.templateFor(it.templateId) }
    if (record == null || template == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("没有正在编辑的病历", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { vm.goBack() }) { Text("返回") }
        }
        return
    }

    val log = remember(record.values[ConsultLog.KEY]) { ConsultLog.parse(record.values[ConsultLog.KEY]) }
    val step = state.consultStep
    val chief = record.values["chief.complaint"].orEmpty()
    var selectedLabel by remember(step) { mutableStateOf("") }
    var answer by remember(step, selectedLabel) { mutableStateOf("") }
    var showHistory by rememberSaveable(record.id) { mutableStateOf(false) }
    var confirmApply by remember { mutableStateOf(false) }
    val selected = step?.options?.firstOrNull { it.label == selectedLabel && it.inputType != "choice" }
    val scroll = rememberScrollState()
    val targets = remember(template.id, record.patient.gender, record.values) { ConsultTargets.targets(template, record) }
    val pendingUpdates = ConsultTargets.buildApplyUpdates(targets, state.consultDrafts)
    val conflictTargets = targets.filter { t ->
        val next = pendingUpdates[t.fieldId] ?: return@filter false
        val existing = record.values[t.fieldId].orEmpty().trim()
        existing.isNotEmpty() && existing != next
    }

    fun requestApply() {
        val updates = ConsultTargets.buildApplyUpdates(targets, state.consultDrafts)
        if (updates.isEmpty()) {
            vm.showMessage("问诊草稿为空，请先填写或等待 AI 生成草稿")
            return
        }
        if (conflictTargets.isNotEmpty()) {
            confirmApply = true
        } else {
            vm.consultApplyDrafts(state.consultDrafts, closeAfter = true)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = { vm.closeConsult() }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "返回病历")
                    }
                },
                title = {
                    Column {
                        Text("AI 引导式问诊", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${template.shortName.ifBlank { template.name }} · 现病史/专科问诊/既往史等一次问清 · 草稿可修改",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { vm.consultRestart() },
                        enabled = !state.consultBusy && state.apiKey.isNotBlank() && chief.isNotBlank(),
                    ) { Text("重新问诊") }
                },
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "主诉：${chief.trim().ifEmpty { "（未填写）" }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "${record.patient.name.ifBlank { "未命名患者" }} · ${template.name} · 已回答 ${log.size} 个问题",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // ---------------- Current question / progress ----------------
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("当前问题", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            if (log.isNotEmpty()) Text("已回答 ${log.size} 问", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        when {
                            chief.isBlank() && state.consultError.isBlank() -> {
                                Text(
                                    "请先返回病历填写「主诉」，AI 才能围绕主诉开始系统问诊。",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(onClick = { vm.closeConsult() }, shape = RoundedCornerShape(12.dp)) { Text("返回病历填写主诉") }
                            }
                            state.consultBusy -> {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Column {
                                        Text("AI 正在思考下一个问题…", style = MaterialTheme.typography.bodySmall)
                                        Text("草稿已保留，可在下方继续修改", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            state.consultError.isNotBlank() -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CriticalContainer(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        state.consultError,
                                        modifier = Modifier.padding(12.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CriticalColor(),
                                    )
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { if (log.isEmpty()) vm.consultStart() else vm.consultRetry() },
                                        shape = RoundedCornerShape(12.dp),
                                    ) { Text("重试") }
                                    if (state.apiKey.isBlank()) {
                                        OutlinedButton(
                                            onClick = { vm.closeConsult(); vm.navigateTab(Screen.SETTINGS) },
                                            shape = RoundedCornerShape(12.dp),
                                        ) { Text("去配置 AI") }
                                    }
                                }
                            }
                            step == null -> {
                                Text("点击「开始问诊」获取第一个问题。", style = MaterialTheme.typography.bodySmall)
                                Button(onClick = { vm.consultStart() }, enabled = !state.consultBusy, shape = RoundedCornerShape(12.dp)) {
                                    Text("开始问诊")
                                }
                            }
                            step.plainText.isNotEmpty() && step.options.isEmpty() && !step.finished -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(step.question, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                                }
                                Button(onClick = { vm.consultRetry() }, shape = RoundedCornerShape(12.dp)) { Text("重试（要求返回选项）") }
                            }
                            step.finished -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("问诊小结", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                        Text(
                                            step.summary.ifBlank { step.question },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                                Text(
                                    "本次问诊已完成。请核对并修改下方各章节草稿，然后一次性写入病历对应字段。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { vm.consultRestart() }, enabled = !state.consultBusy, shape = RoundedCornerShape(12.dp)) { Text("重新问诊") }
                                }
                            }
                            else -> {
                                if (step.stage.isNotBlank()) {
                                    StatusBadge(step.stage, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                                Text(step.question, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "每次只问一个最关键的问题；带「直接下一步」的选项点击即可提交，其余选项需填写内容后提交。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (step.options.isEmpty()) {
                                    Text("AI 未给出可点击选项，请重试。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Button(onClick = { vm.consultRetry() }, shape = RoundedCornerShape(12.dp)) { Text("重试") }
                                }
                                step.options.forEach { option ->
                                    val isChoice = option.inputType == "choice"
                                    val isSel = selectedLabel == option.label
                                    Surface(
                                        onClick = {
                                            selectedLabel = option.label
                                            answer = ""
                                            if (isChoice && !state.consultBusy) vm.consultSubmit(step.question, option.label)
                                        },
                                        enabled = !state.consultBusy,
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                                        contentColor = if (isSel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(option.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                                                if (isChoice) {
                                                    StatusBadge("直接下一步", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                                }
                                                if (option.inputType == "number" || option.inputType == "decimal") {
                                                    StatusBadge(
                                                        "数字" + if (option.unit.isNotBlank()) " · ${option.unit}" else "",
                                                        MaterialTheme.colorScheme.secondaryContainer,
                                                        MaterialTheme.colorScheme.onSecondaryContainer,
                                                    )
                                                }
                                                if (isSel) {
                                                    Icon(
                                                        if (isChoice) Icons.Rounded.ArrowForward else Icons.Rounded.Check,
                                                        contentDescription = if (isChoice) "直接提交" else "已选择",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                            if (option.hint.isNotBlank()) {
                                                Text(option.hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                                if (selected != null) {
                                    ConsultAnswerBox(vm, state, step.question, selected, answer, onAnswer = { answer = it })
                                }
                            }
                        }
                    }
                }

                // ---------------- Live editable per-section drafts ----------------
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("问诊草稿（分章节可修改）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            StatusBadge(
                                if (state.consultBusy) "AI 更新中…" else "实时更新 · 可修改",
                                MaterialTheme.colorScheme.tertiaryContainer,
                                MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        Text(
                            "AI 每得到一个回答都会把内容整理进对应章节字段；你可以直接在各输入框修改，后续提问会基于你的草稿继续完善。全部问完后可一次性写入病历。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val hasDrafts = targets.any { !state.consultDrafts[it.fieldId].isNullOrBlank() }
                        if (!hasDrafts) {
                            Text(
                                "问诊开始后，现病史、专科问诊、既往史、个人史、婚育史/月经史、家族史等草稿会随着问答逐步出现在这里。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            targets.groupBy { it.sectionId }.forEach { (_, sectionTargets) ->
                                val visible = sectionTargets.filter { state.consultDrafts.containsKey(it.fieldId) }
                                if (visible.isNotEmpty()) {
                                    val sectionTitle = visible.first().sectionTitle
                                    Text(sectionTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                    visible.forEach { target ->
                                        val value = state.consultDrafts[target.fieldId].orEmpty()
                                        val isLong = target.type == "textarea" || target.fieldId == "hpi.story" || target.fieldId == "family.history" || target.fieldId == "peds.family.history"
                                        OutlinedTextField(
                                            value = value,
                                            onValueChange = { vm.consultUpdateDraft(target.fieldId, it) },
                                            modifier = Modifier.fillMaxWidth(),
                                            label = { Text(target.label) },
                                            placeholder = {
                                                Text(
                                                    if (target.type == "multi") "多个选项用“；”分隔"
                                                    else target.placeholder.ifBlank { if (target.options.isNotEmpty()) "从可选项中选择" else "请填写${target.label}" }
                                                )
                                            },
                                            supportingText = if (target.options.isNotEmpty()) {
                                                { Text("可选项：${target.options.joinToString("、").take(120)}", style = MaterialTheme.typography.labelSmall) }
                                            } else if (target.hint.isNotBlank()) {
                                                { Text(target.hint.take(120), style = MaterialTheme.typography.labelSmall) }
                                            } else null,
                                            minLines = if (isLong) 3 else 1,
                                            maxLines = if (isLong) 10 else 4,
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VoiceInputChip(vm, onText = { text ->
                                vm.consultUpdateDraft("hpi.story", appendDictation(state.consultDrafts["hpi.story"].orEmpty(), text))
                            })
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${pendingUpdates.size} 个字段 · ${pendingUpdates.values.sumOf { it.length }} 字",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { requestApply() },
                                enabled = pendingUpdates.isNotEmpty() && !state.consultBusy,
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("写入病历并返回") }
                            Text(
                                "将一次写入所有非空草稿字段，返回后仍可逐项核对修改",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (log.isNotEmpty()) {
                    TextButton(onClick = { showHistory = !showHistory }) {
                        Text(if (showHistory) "收起问诊记录（${log.size}）" else "查看问诊记录（${log.size}）")
                    }
                    if (showHistory) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                log.forEachIndexed { index, entry ->
                                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            "${index + 1}. ${entry.question}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text("回答：${entry.answer}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    "AI 生成的问诊问题与各章节草稿仅供参考，请结合患者实际回答逐项核对后使用；涉及危急征象请立即按临床规范处置。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (confirmApply) {
            val names = conflictTargets.take(5).joinToString("、") { it.label } + if (conflictTargets.size > 5) "等 ${conflictTargets.size} 项" else ""
            AlertDialog(
                onDismissRequest = { confirmApply = false },
                title = { Text("覆盖已有病历内容？") },
                text = { Text("以下 ${conflictTargets.size} 个字段已有内容且与草稿不同：$names。继续将用当前草稿覆盖这些字段，其余非空草稿会写入对应字段。是否继续？") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmApply = false
                        vm.consultApplyDrafts(state.consultDrafts, closeAfter = true)
                    }) { Text("覆盖并写入") }
                },
                dismissButton = { TextButton(onClick = { confirmApply = false }) { Text("取消") } },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsultAnswerBox(
    vm: AppViewModel,
    state: AppState,
    question: String,
    option: ConsultOption,
    answer: String,
    onAnswer: (String) -> Unit,
) {
    val isNum = option.inputType == "number"
    val isDec = option.inputType == "decimal"
    val numeric = isNum || isDec
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("已选择：${option.label}", style = MaterialTheme.typography.titleSmall)
            if (option.hint.isNotBlank()) {
                Text(option.hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                value = answer,
                onValueChange = { v ->
                    onAnswer(
                        if (numeric) v.filter { it.isDigit() || (isDec && it == '.') }.take(8)
                        else v.take(600)
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        if (numeric) "填写数值" + if (option.unit.isNotBlank()) "（${option.unit}）" else ""
                        else "填写具体内容"
                    )
                },
                placeholder = {
                    Text(option.placeholder.ifBlank { option.hint.ifBlank { "请填写患者的实际情况" } })
                },
                singleLine = numeric,
                minLines = if (numeric) 1 else 2,
                maxLines = if (numeric) 1 else 5,
                keyboardOptions = if (numeric) {
                    KeyboardOptions(keyboardType = if (isNum) KeyboardType.Number else KeyboardType.Decimal)
                } else KeyboardOptions.Default,
                suffix = if (numeric && option.unit.isNotBlank()) {
                    {
                        Text(
                            option.unit,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else null,
                shape = RoundedCornerShape(12.dp),
            )
            VoiceInputChip(
                vm = vm,
                enabled = !state.consultBusy,
                onText = { text ->
                    onAnswer(
                        if (numeric) text.filter { it.isDigit() || (isDec && it == '.') }.take(8)
                        else appendDictation(answer, text).take(600)
                    )
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val raw = answer.trim()
                        if (raw.isNotEmpty()) {
                            val value = if (numeric && option.unit.isNotBlank() && !raw.endsWith(option.unit)) {
                                "$raw${option.unit}"
                            } else raw
                            vm.consultSubmit(question, value)
                        }
                    },
                    enabled = answer.isNotBlank() && !state.consultBusy,
                    shape = RoundedCornerShape(12.dp),
                ) { Text("提交并继续") }
                Text(
                    "回答保存在本机并整理进下方草稿",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
