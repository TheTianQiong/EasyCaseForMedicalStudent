package app.easycase.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.easycase.core.AppVersion
import app.easycase.core.RecordEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel, state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val presets = state.catalog.aiPresets

    var presetId by rememberSaveable { mutableStateOf(state.aiSettings.presetId) }
    var baseUrl by rememberSaveable { mutableStateOf(state.aiSettings.baseUrl) }
    var model by rememberSaveable { mutableStateOf(state.aiSettings.model) }
    var temperature by rememberSaveable { mutableStateOf(state.aiSettings.temperature.toFloat()) }
    var apiKey by remember { mutableStateOf(state.apiKey) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }
    var testOk by remember { mutableStateOf(false) }
    var pendingBackup by remember { mutableStateOf("") }

    fun candidate() = state.aiSettings.copy(
        presetId = presetId,
        baseUrl = baseUrl.trim(),
        model = model.trim(),
        temperature = temperature.toDouble().coerceIn(0.0, 1.0),
    )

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

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = {
                Column {
                    Text("设置", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "AI 助手 · 数据备份 · 关于",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SettingsCard(title = "AI 助手", subtitle = "支持任意 OpenAI 兼容的 /chat/completions 接口") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        Text(
                            "隐私提示：使用 AI 审核、补全、润色或问答时，会将去标识化后的病历文本发送给你选择的模型服务（不发送患者姓名、住址、科室病区、床号、记录者）。请遵守所在医院/学校的数据管理规定，勿记录不必要的敏感身份信息。",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text("选择服务商", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { preset ->
                            SelectChip(
                                text = preset.name,
                                selected = presetId == preset.id,
                                onClick = {
                                    presetId = preset.id
                                    if (preset.baseUrl.isNotBlank()) {
                                        baseUrl = preset.baseUrl
                                        model = preset.model
                                    }
                                    testResult = ""
                                },
                            )
                        }
                    }
                    val currentPreset = presets.firstOrNull { it.id == presetId }
                    if (currentPreset != null && currentPreset.note.isNotBlank()) {
                        Text(
                            currentPreset.note,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("接口地址 Base URL") },
                        placeholder = { Text("https://api.deepseek.com/v1") },
                        singleLine = true,
                        supportingText = { Text("填写到 /v1 等版本路径即可，程序会自动拼接 /chat/completions") },
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("模型名称") },
                        placeholder = { Text("deepseek-chat / qwen-plus / glm-4-flash") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("API Key") },
                        placeholder = { Text("sk-…") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "隐藏" else "显示") }
                        },
                        supportingText = { Text("使用 Android Keystore（AES-GCM）加密保存在本机，不会写入备份文件或发送到其他位置。") },
                    )
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "创造性（temperature）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                String.format(Locale.US, "%.1f", temperature),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        Slider(
                            value = temperature,
                            onValueChange = { temperature = (kotlin.math.round(it * 10f) / 10f).coerceIn(0f, 1f) },
                            valueRange = 0f..1f,
                            steps = 9,
                        )
                        Text(
                            "建议 0.1–0.3：输出更稳定；过高可能降低 JSON 结构化结果的可靠性。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                vm.saveAiSettings(candidate(), apiKey)
                                testResult = ""
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("保存设置") }
                        OutlinedButton(
                            onClick = {
                                testing = true
                                testResult = ""
                                scope.launch {
                                    val result = runCatching { vm.testConnection(candidate(), apiKey) }
                                    result.onSuccess {
                                        testOk = true
                                        testResult = "连接成功，模型回复：${it.trim().take(60)}"
                                    }.onFailure {
                                        testOk = false
                                        testResult = "连接失败：${it.message ?: "未知错误"}"
                                    }
                                    testing = false
                                }
                            },
                            enabled = !testing,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            if (testing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (testing) "测试中…" else "测试连接")
                        }
                    }
                    if (testResult.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (testOk) SuccessColor().copy(alpha = 0.12f) else CriticalContainer(),
                        ) {
                            Text(
                                testResult,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (testOk) SuccessColor() else CriticalColor(),
                            )
                        }
                    }
                }
            }

            item {
                SettingsCard(title = "版本与更新", subtitle = "当前版本 ${AppVersion.display}") {
                    Text("更新渠道", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectChip("正式版（stable）", state.updateChannel == "stable", onClick = { vm.setUpdateChannel("stable") })
                        SelectChip("测试版（beta）", state.updateChannel == "beta", onClick = { vm.setUpdateChannel("beta") })
                    }
                    Text(
                        if (state.updateChannel == "beta") "测试版会优先获得新功能，但稳定性可能不如正式版；可随时切回正式版。"
                        else "正式版经过完整测试，适合日常使用；切换到测试版可提前体验新功能。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("启动时自动检查更新", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "发现新版本时弹窗提示，下载后自动校验 SHA-256",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = state.autoCheckUpdate, onCheckedChange = { vm.setAutoCheckUpdate(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { vm.checkForUpdate(manual = true) }, enabled = !state.updateChecking, shape = RoundedCornerShape(12.dp)) {
                            if (state.updateChecking) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (state.updateChecking) "检查中…" else "检查更新")
                        }
                        Text(
                            "更新服务：release.878624.xyz",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "版本号格式：主版本.次版本.修订（YYYYMMDD当日序号）。安装包来自发布页，APK 以 ZIP 分发；下载后校验 SHA-256 再调用系统安装器。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SettingsCard(title = "数据管理", subtitle = "本机共保存 ${state.records.size} 份病历") {
                    Text(
                        "备份文件包含全部病历及患者信息，请妥善保管。导出的「病历文件」可在 Android 与 Windows 端之间互相导入，同一病历按更新时间保留较新版本。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                pendingBackup = vm.exportBackupJson()
                                backupLauncher.launch("easycase-backup-${RecordEngine.stampForFile()}.json")
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("导出全部备份") }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("导入病历 / 备份") }
                    }
                    Text(
                        "病历默认保存在应用私有目录，卸载应用或清除数据会删除本机病历，请定期备份。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SettingsCard(title = "关于易病历", subtitle = "EasyCase · Android v${AppVersion.display}") {
                    Text(
                        "面向医学生与规培医师的病历采集与质控训练工具：按科室模板采集病史、问诊清单与体格检查，内置规则自动检查，并可通过自备 API Key 使用 AI 审核、补全、润色与问答。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "模板库版本：${state.catalog.updatedAt} · 共 ${state.catalog.templates.size} 个科室模板",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                    ) {
                        Text(
                            "免责声明：本工具用于医学教学与病历书写训练，不替代医院电子病历系统、上级医师诊疗决策及临床规范。AI 生成内容可能不准确，必须逐项核实后使用；临床警示仅作提醒。",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
}
