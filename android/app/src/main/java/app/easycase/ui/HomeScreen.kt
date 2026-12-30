package app.easycase.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.easycase.core.RecordEngine
import app.easycase.core.RecordEngine.stampForFile
import app.easycase.data.CaseRecord
import app.easycase.data.Template
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<CaseRecord?>(null) }
    var pendingBackup by remember { mutableStateOf("") }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { FileIo.readText(context, uri) } }
                result.onSuccess { vm.importJson(it) }
                    .onFailure { vm.showMessage("读取失败：${it.message ?: "无法读取文件"}") }
            }
        }
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                val content = pendingBackup
                val ok = withContext(Dispatchers.IO) { FileIo.writeText(context, uri, content) }
                vm.showMessage(if (ok) "备份已导出（${vm.state.value.records.size} 份病历）" else "写入文件失败，请重试")
            }
        }
    }

    val templates = state.catalog.templates
    val sorted = remember(state.records) { state.records.sortedByDescending { it.updatedAt } }
    val filtered = remember(sorted, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) sorted else sorted.filter { rec ->
            listOf(rec.patient.name, rec.templateName, rec.values["chief.complaint"].orEmpty(), rec.values["diag.primary"].orEmpty())
                .any { it.lowercase().contains(q) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = {
                Column {
                    Text("易病历", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "EasyCase · 临床病历采集与 AI 质控",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text("导入") }
                TextButton(onClick = {
                    pendingBackup = vm.exportBackupJson()
                    backupLauncher.launch("easycase-backup-${stampForFile()}.json")
                }) { Text("备份") }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { HeroCard(state, onNew = { vm.navigateTab(Screen.TEMPLATES) }) }
            item { QuickStartRow(templates, onPick = { vm.createRecord(it.id) }) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("最近病历", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(
                            "${filtered.size} 份",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true,
                        placeholder = { Text("搜索姓名、模板、主诉或诊断") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "清除搜索")
                                }
                            }
                        },
                    )
                }
            }
            if (filtered.isEmpty()) {
                item { EmptyCases(hasAny = sorted.isNotEmpty()) { vm.navigateTab(Screen.TEMPLATES) } }
            } else {
                items(filtered, key = { it.id }) { rec ->
                    val tpl = templates.firstOrNull { it.id == rec.templateId }
                    RecordCard(
                        record = rec,
                        template = tpl,
                        onClick = { vm.openRecord(rec.id) },
                        onDelete = { deleteTarget = rec },
                    )
                }
            }
            item { PrivacyNote() }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除病历？") },
            text = {
                Text("将永久删除${if (target.patient.name.isNotBlank()) "「${target.patient.name}」" else "这份"}病历且无法恢复。建议先导出备份。")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteRecord(target.id)
                    deleteTarget = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun HeroCard(state: AppState, onNew: () -> Unit) {
    val total = state.records.size
    val completed = state.records.count { it.status == "completed" }
    val draft = total - completed
    val gradient = if (isDarkTheme()) {
        listOf(Color(0xFF115E59), Color(0xFF164E63))
    } else {
        listOf(Color(0xFF0F766E), Color(0xFF0E7490))
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(gradient))
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "规范大病历，\n从第一份采集开始",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                lineHeight = 30.sp,
            )
            Text(
                "按科室模板完成病史与查体采集，辅以问诊清单、红旗预警和 AI 审核、补全、润色。",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.88f),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                HeroMetric("总病历", total.toString(), Modifier.weight(1f))
                HeroMetric("草稿", draft.toString(), Modifier.weight(1f))
                HeroMetric("已完成", completed.toString(), Modifier.weight(1f))
            }
            Button(
                onClick = onNew,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0F766E)),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("新建病历", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun HeroMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
private fun isDarkTheme(): Boolean = androidx.compose.foundation.isSystemInDarkTheme()

@Composable
private fun QuickStartRow(templates: List<Template>, onPick: (Template) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("快速开始", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                "点选科室直接新建",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(templates, key = { it.id }) { tpl ->
                Card(
                    onClick = { onPick(tpl) },
                    modifier = Modifier.width(112.dp).liquidGlassLens(RoundedCornerShape(18.dp)),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TemplateAvatar(tpl.accent, tpl.icon, 38.dp)
                        Text(tpl.shortName.ifBlank { tpl.name }, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(
                            tpl.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordCard(record: CaseRecord, template: Template?, onClick: () -> Unit, onDelete: () -> Unit) {
    val progress = remember(record, template) { template?.let { RecordEngine.progress(record, it) } }
    val name = record.patient.name.ifBlank { "未命名患者" }
    val unit = when (record.patient.ageUnit) {
        "month" -> "月"
        "day" -> "天"
        else -> "岁"
    }
    val gender = when (record.patient.gender) {
        "male" -> "男"
        "female" -> "女"
        "other" -> "其他"
        else -> "性别未填"
    }
    val age = if (record.patient.age.isBlank()) "年龄未填" else record.patient.age + unit
    val preview = record.values["chief.complaint"]?.takeIf { it.isNotBlank() }
        ?: record.values["diag.primary"]?.lineSequence()?.firstOrNull { it.isNotBlank() }
        ?: "尚未填写主诉"
    val completed = record.status == "completed"
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().liquidGlassLens(RoundedCornerShape(18.dp)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TemplateAvatar(template?.accent ?: "#0F766E", template?.icon ?: "", 42.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        StatusBadge(
                            if (completed) "已完成" else "草稿",
                            if (completed) SuccessColor().copy(alpha = 0.15f) else MaterialTheme.colorScheme.secondaryContainer,
                            if (completed) SuccessColor() else MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Text(
                        "${record.templateName.ifBlank { template?.name.orEmpty() }} · $gender · $age",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "删除病历", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
                LinearProgressIndicator(
                    progress = { progress?.requiredRatio ?: 0f },
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = if (completed) SuccessColor() else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${progress?.percent ?: 0}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
                Text(
                    preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    formatUpdated(record.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyCases(hasAny: Boolean, onBrowse: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Rounded.Description,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                if (hasAny) "没有匹配的病历" else "还没有病历",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (hasAny) "换个关键词试试，或清除搜索条件。" else "从「快速开始」选择科室模板，或进入模板库查看每个科室的问诊清单和专属查体。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (!hasAny) {
                Button(onClick = onBrowse, shape = RoundedCornerShape(14.dp)) { Text("浏览科室模板") }
            }
        }
    }
}

@Composable
private fun PrivacyNote() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            Icons.Rounded.Lock,
            contentDescription = null,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "病历仅保存在本机应用私有目录，可随时导出 .json 备份或用「备份」迁移到电脑端。使用 AI 功能时会隐去患者姓名、住址、科室、床号与记录者。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
