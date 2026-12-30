package app.easycase.ui

import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.easycase.core.AppLog
import app.easycase.core.AppearanceOptions
import app.easycase.core.AppVersion
import app.easycase.core.OnlineOcrClient
import app.easycase.core.OcrPresets
import app.easycase.core.ProviderGuides
import app.easycase.core.SavedProviderKey
import app.easycase.core.QrCodeReader
import app.easycase.core.QrSync
import app.easycase.core.RecordEngine
import app.easycase.core.VoicePresets
import app.easycase.data.AiSettings
import app.easycase.data.ProviderProfile
import app.easycase.data.SyncConfig
import app.easycase.data.ToolSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class SettingsCategory(val key: String, val title: String, val icon: ImageVector) {
    APPEARANCE("appearance", "外观", Icons.Rounded.Palette),
    AI("ai", "AI 助手", Icons.Rounded.AutoAwesome),
    TOOLS("tools", "OCR 与语音输入", Icons.Rounded.Mic),
    QR("qr", "扫码同步设置", Icons.Rounded.QrCodeScanner),
    SYNC("sync", "同步与备份", Icons.Rounded.Cloud),
    DATA("data", "数据管理", Icons.Rounded.Storage),
    UPDATE("update", "版本与更新", Icons.Rounded.Update),
    LOGS("logs", "运行日志", Icons.Rounded.BugReport),
    DEV("dev", "开发者工具", Icons.Rounded.Build),
    TERMS("terms", "使用条款", Icons.Rounded.Description),
    ABOUT("about", "关于", Icons.Rounded.Info),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel, state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var categoryKey by rememberSaveable { mutableStateOf("") }
    val categories = remember(state.developerMode) {
        SettingsCategory.entries.filter { it != SettingsCategory.DEV || state.developerMode }
    }
    val category = categories.firstOrNull { it.key == categoryKey }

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

    BackHandler(enabled = category != null) { categoryKey = "" }

    Column(Modifier.fillMaxSize()) {
        if (category == null) {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text("设置", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "外观 · AI · 同步 · 数据 · 日志与关于",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(categories.size, key = { categories[it].key }) { index ->
                    SettingsHubRow(
                        category = categories[index],
                        subtitle = hubSubtitle(categories[index], state),
                        onClick = { categoryKey = categories[index].key },
                    )
                }
                item {
                    Text(
                        "点击任意大项进入详细设置。修改会立即保存并在本机生效。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }
        } else {
            SettingsDetailScaffold(category = category, onBack = { categoryKey = "" }) {
                when (category) {
                    SettingsCategory.APPEARANCE -> AppearanceDetail(vm, state)
                    SettingsCategory.AI -> AiSettingsDetail(vm, state)
                    SettingsCategory.TOOLS -> ToolsDetail(vm, state)
                    SettingsCategory.QR -> QrSyncDetail(vm, state)
                    SettingsCategory.SYNC -> SyncDetail(vm, state)
                    SettingsCategory.DATA -> DataDetail(vm, state, onExportBackup = {
                        pendingBackup = vm.exportBackupJson()
                        backupLauncher.launch("easycase-backup-${RecordEngine.stampForFile()}.json")
                    }, onImport = { importLauncher.launch(arrayOf("*/*")) })
                    SettingsCategory.UPDATE -> UpdateDetail(vm, state)
                    SettingsCategory.LOGS -> LogsDetail(vm)
                    SettingsCategory.DEV -> DeveloperDetail(vm, state)
                    SettingsCategory.TERMS -> TermsDetail(state)
                    SettingsCategory.ABOUT -> AboutDetail(state, vm, onOpenTerms = { categoryKey = SettingsCategory.TERMS.key })
                }
            }
        }
    }
}

private fun hubSubtitle(category: SettingsCategory, state: AppState): String = when (category) {
    SettingsCategory.APPEARANCE -> {
        val mode = when (state.themeMode) {
            "light" -> "白天"
            "dark" -> "黑夜"
            else -> "跟随系统"
        }
        val color = ThemeColorPresets.firstOrNull { it.id == state.themeColor }?.label ?: "青黛"
        "主题模式：$mode · 主题色：$color"
    }
    SettingsCategory.AI -> if (state.apiKey.isBlank()) "未配置 API Key · 模型 ${state.aiSettings.model}" else "已配置 · ${state.aiSettings.model}"
    SettingsCategory.TOOLS -> {
        val ocr = OcrPresets.items.firstOrNull { it.id == state.ocrSettings.presetId }?.name ?: "在线 OCR 未配置"
        val voice = when (state.voiceSettings.presetId) {
            "system" -> "系统语音识别"
            "siliconflow" -> "硅基流动 SenseVoice"
            else -> "自定义语音转写"
        }
        "手写 OCR：$ocr · 语音输入：$voice"
    }
    SettingsCategory.QR -> "扫描电脑版「设置 → 扫码同步设置」生成的二维码，快速应用外观、AI、OCR/语音与同步配置"
    SettingsCategory.SYNC -> when (state.syncConfig.provider) {
        "webdav" -> "WebDAV" + (if (state.lastSyncAt.isNotBlank()) " · 上次同步 ${state.lastSyncAt.take(16).replace('T', ' ')}" else " · 尚未同步")
        "s3" -> "S3 兼容存储" + (if (state.lastSyncAt.isNotBlank()) " · 上次同步 ${state.lastSyncAt.take(16).replace('T', ' ')}" else " · 尚未同步")
        else -> "未配置 · 支持 WebDAV 与 S3 兼容存储同步病历和设置"
    }
    SettingsCategory.DATA -> "本机共保存 ${state.records.size} 份病历 · 导入 / 导出备份"
    SettingsCategory.UPDATE -> "当前版本 ${AppVersion.display} · ${if (state.updateChannel == "beta") "测试版" else "正式版"}渠道"
    SettingsCategory.LOGS -> "查看、复制、分享或导出脱敏后的运行日志，便于排查问题"
    SettingsCategory.DEV -> "诊断信息、OLED 检测、测试日志与外观重置"
    SettingsCategory.TERMS -> "用户使用条款与隐私说明 · 版本 ${state.termsDoc.version}"
    SettingsCategory.ABOUT -> "易病历 EasyCase · Android v${AppVersion.display}"
}

@Composable
private fun SettingsHubRow(category: SettingsCategory, subtitle: String, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        category.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(category.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = "进入", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDetailScaffold(category: SettingsCategory, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回设置")
                }
            },
            title = {
                Text(category.title, style = MaterialTheme.typography.titleLarge)
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            content()
        }
    }
}

// ---------------------------------------------------------------------------
// Appearance
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceDetail(vm: AppViewModel, state: AppState) {
    SettingsCard(title = "主题模式", subtitle = "白天 / 黑夜 / 跟随系统自动切换") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectChip("跟随系统", state.themeMode == "system", onClick = { vm.setThemeMode("system") })
            SelectChip("白天（浅色）", state.themeMode == "light", onClick = { vm.setThemeMode("light") })
            SelectChip("黑夜（深色）", state.themeMode == "dark", onClick = { vm.setThemeMode("dark") })
        }
        Text(
            "跟随系统会随手机的深色模式自动切换；白天/黑夜模式只影响本应用，切换后立即生效并保存在本机。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsCard(title = "主题外观颜色", subtitle = "选择预设主题色，或跟随系统主题色（Android 12+ 壁纸取色）") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ThemeColorPresets.forEach { preset ->
                ThemeSwatch(
                    preset = preset,
                    selected = state.themeColor == preset.id,
                    onClick = { vm.setThemeColor(preset.id) },
                )
            }
        }
        val current = ThemeColorPresets.firstOrNull { it.id == state.themeColor }
        Text(
            when {
                state.themeColor == "system" -> "当前：跟随系统主题色。Android 12 及以上会读取系统壁纸的取色方案（Material You）；较低版本自动使用「青黛」色。"
                else -> "当前：${current?.label ?: "青黛"}（${current?.seedHex ?: "#0F766E"}）。主题色会应用到按钮、选中状态、进度条与强调文字。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("预览", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {}, shape = RoundedCornerShape(12.dp)) { Text("主要按钮") }
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            "标签容器",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(
                            "次要标签",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Text("这是一段正文示例，用于预览当前主题下的文字与背景对比度。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    SettingsCard(title = "界面材质", subtitle = "经典纯色 / 毛玻璃 / 液态玻璃") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectChip("经典纯色", state.glassStyle == AppearanceOptions.GLASS_CLASSIC, onClick = { vm.setGlassStyle(AppearanceOptions.GLASS_CLASSIC) })
            SelectChip("毛玻璃", state.glassStyle == AppearanceOptions.GLASS_FROSTED, onClick = { vm.setGlassStyle(AppearanceOptions.GLASS_FROSTED) })
            SelectChip("液态玻璃", state.glassStyle == AppearanceOptions.GLASS_LIQUID, onClick = { vm.setGlassStyle(AppearanceOptions.GLASS_LIQUID) })
        }
        Text(
            "仿 iOS 系统材质：毛玻璃为柔和的半透明磨砂表层 + 低饱和浅色模糊背景；液态玻璃为更通透的玻璃表层 + 顶部高光与柔和边缘反光。两种材质都会与当前主题色/深浅色模式配合。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsCard(title = "动画效果", subtitle = "关闭后页面切换、导航栏展开、折叠与按钮动画立即完成，适合旧设备或性能较弱机型") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (state.animationsEnabled) "已开启动画效果" else "已关闭动画效果", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "关闭后不影响功能使用：页面直接切换、导航展开/收起与折叠/展开瞬时生效，按压按钮不再缩放，液态玻璃背景停止流动。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LiquidGlassSwitch(checked = state.animationsEnabled, onCheckedChange = { vm.setAnimationsEnabled(it) })
        }
    }

    SettingsCard(title = "纯黑模式（OLED）", subtitle = "检测 OLED 屏幕，深色主题下使用 #000000 纯黑背景") {
        val pureBlackActive = AppearanceOptions.effectivePureBlack(state.pureBlackMode, state.oledDetected)
        Text(
            "屏幕检测：${if (state.oledDetected) "检测到 OLED 屏幕" else "未检测到 OLED（LCD 或无法确认）"} · 当前：${when {
                !pureBlackActive -> "未启用"
                state.themeMode == "light" -> "将在深色主题下生效"
                else -> "已启用纯黑背景"
            }}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectChip("自动（OLED 时启用）", state.pureBlackMode == AppearanceOptions.PURE_BLACK_AUTO, onClick = { vm.setPureBlackMode(AppearanceOptions.PURE_BLACK_AUTO) })
            SelectChip("开启", state.pureBlackMode == AppearanceOptions.PURE_BLACK_ON, onClick = { vm.setPureBlackMode(AppearanceOptions.PURE_BLACK_ON) })
            SelectChip("关闭", state.pureBlackMode == AppearanceOptions.PURE_BLACK_OFF, onClick = { vm.setPureBlackMode(AppearanceOptions.PURE_BLACK_OFF) })
        }
        Text(
            "纯黑模式仅在深色主题下生效，将页面背景与各层卡片底色替换为纯黑 #000000，适合 OLED 屏幕省电与高对比显示。Android 没有公开的 OLED 检测接口，应用会读取屏幕面板信息并结合机型特征做尽力检测，结果供参考，可随时手动开启/关闭。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsCard(title = "病历导航栏样式", subtitle = "选择单字纵条或可移动的悬浮图标") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectChip("单字导航条", state.navRailStyle == AppearanceOptions.NAV_STYLE_STRIP, onClick = { vm.setNavRailStyle(AppearanceOptions.NAV_STYLE_STRIP) })
            SelectChip("悬浮图标（可拖动）", state.navRailStyle == AppearanceOptions.NAV_STYLE_FLOATING, onClick = { vm.setNavRailStyle(AppearanceOptions.NAV_STYLE_FLOATING) })
        }
        Text(
            "单字导航条：病历页右侧竖向显示「信、主、现、专、既、个、婚、家、生、体、专、辅、诊、治…」单字，点击直达大项；悬浮图标：收起为一个可拖动到页面任意位置的图标按钮，点击后展开完整导航栏。两种样式都支持按住大项向左滑/长按展开二级小项面板。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsCard(title = "病历导航栏透明度", subtitle = "未选中/未展开导航栏时的不透明度") {
        var sliderValue by remember(state.navRailOpacity) { mutableStateOf(state.navRailOpacity) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "${(sliderValue * 100).toInt()}%",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { vm.setNavRailOpacity(sliderValue) },
                valueRange = 0.15f..1.0f,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "数值越高越清晰；未选中（单字导航条空闲或悬浮图标未展开）时按此透明度显示，点击展开/操作期间恢复完全不透明。导航栏悬浮在病历页上，不占用内容宽度。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeSwatch(preset: ThemeColorPreset, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .pressScale()
            .clickable { onClick() }
            .padding(vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .then(
                    if (preset.id == "system") {
                        Modifier.background(
                            Brush.sweepGradient(
                                listOf(
                                    Color(0xFF0F766E), Color(0xFF2563EB), Color(0xFF7C3AED),
                                    Color(0xFFE11D48), Color(0xFFD97706), Color(0xFF16A34A), Color(0xFF0F766E),
                                )
                            )
                        )
                    } else {
                        Modifier.background(parseHexColor(preset.seedHex))
                    }
                )
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = "已选择",
                    tint = Color.White,
                    modifier = Modifier
                        .size(20.dp)
                        .background(Color.Black.copy(alpha = 0.25f), CircleShape)
                        .padding(2.dp),
                )
            }
        }
        Spacer(Modifier.size(4.dp))
        Text(
            preset.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------
// AI assistant
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSettingsDetail(vm: AppViewModel, state: AppState) {
    val presets = state.catalog.aiPresets.map { ProviderOption(it.id, it.name, it.baseUrl, it.model, it.note) }
    var editingProfile by remember { mutableStateOf<ProviderProfile?>(null) }
    var editingPreset by remember { mutableStateOf<ProviderOption?>(null) }
    var editingNew by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf("") }

    fun openProfile(profile: ProviderProfile) {
        editingKey = vm.getProviderKey("ai", profile.id)
        editingProfile = profile
        editingPreset = null
        editingNew = false
    }
    fun openPreset(preset: ProviderOption) {
        editingKey = ""
        editingProfile = null
        editingPreset = preset
        editingNew = false
    }
    fun openNew() {
        editingKey = ""
        editingProfile = null
        editingPreset = null
        editingNew = true
    }
    fun closeEditor() {
        editingProfile = null
        editingPreset = null
        editingNew = false
        editingKey = ""
    }

    SettingsCard(title = "AI 助手", subtitle = "常见 AI 服务商列表：已配置的置顶，点击任意配置可修改；列表末尾可新增配置") {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ) {
            Text(
                "隐私提示：使用 AI 审核、补全、润色、问答、拍照整理或智能问诊时，会将去标识化后的病历文本发送给你选择的模型服务（不发送患者姓名、住址、科室病区、床号、记录者）。请遵守所在医院/学校的数据管理规定，勿记录不必要的敏感身份信息。",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        ProviderListSection(
            profiles = state.aiProfiles,
            activeId = state.activeAiProfileId,
            commonPresets = presets,
            icon = Icons.Rounded.AutoAwesome,
            isConfigured = { p -> vm.getProviderKey("ai", p.id).isNotBlank() || (p.id != "default" && p.baseUrl.isNotBlank() && p.model.isNotBlank()) },
            configuredSubtitle = { profile ->
                "${profile.model.ifBlank { "未填写模型" }} · ${profile.baseUrl.ifBlank { "未填写接口" }}"
            },
            presetSubtitle = { preset ->
                if (preset.note.isNotBlank()) "${preset.model.ifBlank { "自定义" }} · ${preset.note}" else preset.model
            },
            onEditProfile = { openProfile(it) },
            onEditPreset = { openPreset(it) },
            onAddNew = { openNew() },
        )
        Text(
            "已配置的供应商会显示在最上方，点击一行即可修改名称/接口/模型/API Key、删除或改回其他供应商；未配置的常见服务商点击后填写 API Key 即可添加。API Key 按配置分别使用 Android Keystore 加密保存在本机，不写入备份、不随同步上传。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    AiUsageStatsSection(state.aiUsage)

    if (editingProfile != null || editingPreset != null || editingNew) {
        val profile = editingProfile
        val preset = editingPreset
        ProviderEditDialog(
            categoryTitle = "AI 供应商",
            presets = presets,
            initialProfile = profile,
            initialPresetId = profile?.presetId ?: preset?.id ?: "custom",
            initialName = profile?.name ?: preset?.name ?: "",
            initialBase = profile?.baseUrl ?: preset?.baseUrl ?: "",
            initialModel = profile?.model ?: "",
            initialKey = editingKey,
            initialTemperature = profile?.temperature?.toFloat() ?: 0.2f,
            initialPromptMode = "auto",
            showTemperature = true,
            showPromptMode = false,
            canDelete = profile != null,
            onDismiss = { closeEditor() },
            onSave = { name, presetId, base, model, key, temperature, _ ->
                val settings = AiSettings(presetId = presetId, baseUrl = base.trim(), model = model.trim(), temperature = temperature.toDouble().coerceIn(0.0, 1.0))
                if (profile != null) {
                    vm.updateAiProfile(profile.id, name, settings, key)
                    vm.activateAiProfile(profile.id)
                } else {
                    vm.saveAiProfileAsNew(name, settings, key)
                }
                closeEditor()
            },
            onDelete = if (profile != null) {
                { vm.deleteAiProfile(profile.id); closeEditor() }
            } else null,
            onTest = { presetId, base, model, key, temperature ->
                vm.testConnection(AiSettings(presetId = presetId, baseUrl = base.trim(), model = model.trim(), temperature = temperature.toDouble().coerceIn(0.0, 1.0)), key)
            },
            sharedKeys = buildList {
                state.aiProfiles.filter { it.id != profile?.id }.forEach { p ->
                    val k = vm.getProviderKey("ai", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("AI 助手 · ${p.name}", p.presetId, p.baseUrl, k))
                }
                state.ocrProfiles.forEach { p ->
                    val k = vm.getProviderKey("ocr", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("OCR · ${p.name}", p.presetId, p.baseUrl, k))
                }
                state.voiceProfiles.forEach { p ->
                    val k = vm.getProviderKey("voice", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("语音 · ${p.name}", p.presetId, p.baseUrl, k))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QrSyncDetail(vm: AppViewModel, state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pasted by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }

    fun applyRaw(raw: String) {
        error = ""
        result = ""
        runCatching { vm.applyQrSync(raw) }
            .onSuccess { result = it }
            .onFailure { error = it.message ?: "同步码解析失败，请确认二维码来自电脑版易病历" }
    }

    LaunchedEffect(pendingUri) {
        val uri = pendingUri ?: return@LaunchedEffect
        // Do not reset pendingUri before decoding: changing the key would cancel this coroutine
        // mid-flight and leave the busy indicator stuck forever.
        busy = true
        error = ""
        result = ""
        val decoded = try {
            withContext(Dispatchers.IO) { runCatching { QrCodeReader.decode(context, uri) } }
        } finally {
            busy = false
        }
        decoded.onSuccess { applyRaw(it) }.onFailure { error = it.message ?: "二维码识别失败，请重试" }
        if (pendingUri == uri) pendingUri = null
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = cameraFile
        if (ok && file != null && file.exists()) pendingUri = Uri.fromFile(file)
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pendingUri = uri
    }

    fun openCamera() {
        try {
            val dir = File(context.cacheDir, "qr").apply { mkdirs() }
            val file = File(dir, "qr_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            cameraFile = file
            error = ""
            takePicture.launch(uri)
        } catch (e: Exception) {
            error = "无法启动相机：${e.message ?: "未知错误"}。可改用「选择二维码图片」或粘贴同步码。"
        }
    }

    SettingsCard(title = "从电脑快速同步设置", subtitle = "电脑版「设置 → 扫码同步设置」生成二维码，手机扫码即可应用") {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "同步内容：主题模式与主题色、AI 服务商/接口地址/模型/temperature、OCR 与语音输入的服务商/地址/模型、更新渠道与自动检查、同步方式与配置（地址、用户名、Bucket、WebDAV/S3 密码与密钥），以及 AI / OCR / 语音 API Key（电脑端默认包含，可取消勾选）。同步码不包含病历数据；包含密钥时请勿让他人看到或截图分享。",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { openCamera() }, enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("拍摄二维码") }
            OutlinedButton(onClick = { error = ""; pickImage.launch("image/*") }, enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("选择二维码图片") }
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("正在识别二维码并应用设置…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (result.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = SuccessColor().copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
                Text(result, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = SuccessColor())
            }
        }
        if (error.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                Text(error, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = CriticalColor())
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        OutlinedTextField(
            value = pasted,
            onValueChange = { pasted = it.take(4000) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("或粘贴同步码（ECASE1:…）") },
            placeholder = { Text("在电脑端点击「复制同步码」后粘贴到这里") },
            minLines = 2,
            maxLines = 5,
            shape = RoundedCornerShape(12.dp),
        )
        Button(
            onClick = { applyRaw(pasted.trim()) },
            enabled = !busy && pasted.isNotBlank(),
            shape = RoundedCornerShape(12.dp),
        ) { Text("解析并应用同步码") }
        Text(
            "应用后立即生效：外观主题、AI 接口、OCR/语音输入、更新渠道、同步配置会合并到本机；如同步码包含 API Key 与同步密码/密钥，也会一并更新，否则保留本机已保存的值。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// Online OCR (handwriting) & voice input
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsDetail(vm: AppViewModel, state: AppState) {
    val ocrPresets = OcrPresets.items.map { ProviderOption(it.id, it.name, it.baseUrl, it.model, it.note) }
    val voicePresets = VoicePresets.items.map { ProviderOption(it.id, it.name, it.baseUrl, it.model, it.note) }

    var ocrEditingProfile by remember { mutableStateOf<ProviderProfile?>(null) }
    var ocrEditingPreset by remember { mutableStateOf<ProviderOption?>(null) }
    var ocrEditingNew by remember { mutableStateOf(false) }
    var ocrEditingKey by remember { mutableStateOf("") }
    fun openOcrProfile(profile: ProviderProfile) {
        ocrEditingKey = vm.getProviderKey("ocr", profile.id)
        ocrEditingProfile = profile; ocrEditingPreset = null; ocrEditingNew = false
    }
    fun openOcrPreset(preset: ProviderOption) {
        ocrEditingKey = ""; ocrEditingProfile = null; ocrEditingPreset = preset; ocrEditingNew = false
    }
    fun openOcrNew() {
        ocrEditingKey = ""; ocrEditingProfile = null; ocrEditingPreset = null; ocrEditingNew = true
    }
    fun closeOcrEditor() {
        ocrEditingProfile = null; ocrEditingPreset = null; ocrEditingNew = false; ocrEditingKey = ""
    }

    var voiceEditingProfile by remember { mutableStateOf<ProviderProfile?>(null) }
    var voiceEditingPreset by remember { mutableStateOf<ProviderOption?>(null) }
    var voiceEditingNew by remember { mutableStateOf(false) }
    var voiceEditingKey by remember { mutableStateOf("") }
    fun openVoiceProfile(profile: ProviderProfile) {
        voiceEditingKey = vm.getProviderKey("voice", profile.id)
        voiceEditingProfile = profile; voiceEditingPreset = null; voiceEditingNew = false
    }
    fun openVoicePreset(preset: ProviderOption) {
        voiceEditingKey = ""; voiceEditingProfile = null; voiceEditingPreset = preset; voiceEditingNew = false
    }
    fun openVoiceNew() {
        voiceEditingKey = ""; voiceEditingProfile = null; voiceEditingPreset = null; voiceEditingNew = true
    }
    fun closeVoiceEditor() {
        voiceEditingProfile = null; voiceEditingPreset = null; voiceEditingNew = false; voiceEditingKey = ""
    }

    SettingsCard(title = "在线 OCR · 手写识别", subtitle = "常见 OCR 服务商列表：已配置的置顶，点击配置可修改；末尾可新增配置") {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ) {
            Text(
                "隐私提示：使用在线 OCR 时，识别图片/PDF 页面（压缩后）会发送给你选择的视觉模型服务；离线 OCR 不上传文件。请确认图片不包含不必要的患者身份信息，并遵守所在医院/学校的数据管理规定。",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        ProviderListSection(
            profiles = state.ocrProfiles,
            activeId = state.activeOcrProfileId,
            commonPresets = ocrPresets,
            icon = Icons.Rounded.Description,
            isConfigured = { p -> vm.getProviderKey("ocr", p.id).isNotBlank() || (p.id != "default" && p.baseUrl.isNotBlank() && p.model.isNotBlank()) },
            configuredSubtitle = { profile ->
                "${profile.model.ifBlank { "未填写模型" }} · ${profile.baseUrl.ifBlank { "未填写接口" }}"
            },
            presetSubtitle = { preset ->
                if (preset.note.isNotBlank()) "${preset.model.ifBlank { "自定义" }} · ${preset.note}" else preset.model
            },
            onEditProfile = { openOcrProfile(it) },
            onEditPreset = { openOcrPreset(it) },
            onAddNew = { openOcrNew() },
        )
        Text(
            "DeepSeek-OCR 建议选择官方预置：硅基流动 / 魔搭 ModelScope / 官方 vLLM 自建，模型 deepseek-ai/DeepSeek-OCR；官方提示词 Free OCR 与 Convert the document to markdown 会在配置中自动适配。PDF 最多解析前 10 页逐页识别。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsCard(title = "语音输入", subtitle = "在病历文本字段和智能问诊回答处点击「语音输入」即可把语音转为文字（常见语音供应商列表）") {
        ProviderListSection(
            profiles = state.voiceProfiles,
            activeId = state.activeVoiceProfileId,
            commonPresets = voicePresets,
            icon = Icons.Rounded.Mic,
            isConfigured = { p -> p.presetId == "system" || vm.getProviderKey("voice", p.id).isNotBlank() || (p.id != "default" && p.baseUrl.isNotBlank() && p.model.isNotBlank()) },
            configuredSubtitle = { profile ->
                if (profile.presetId == "system") "系统语音识别 · 无需 API Key"
                else "${profile.model.ifBlank { "未填写模型" }} · ${profile.baseUrl.ifBlank { "未填写接口" }}"
            },
            presetSubtitle = { preset ->
                if (preset.note.isNotBlank()) preset.note else preset.model
            },
            onEditProfile = { openVoiceProfile(it) },
            onEditPreset = { openVoicePreset(it) },
            onAddNew = { openVoiceNew() },
        )
        Text(
            "语音输入结果会自动追加到当前字段末尾（自动补中文逗号）；请核对后使用，尤其是药名、剂量、数值和阴阳性描述。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (ocrEditingProfile != null || ocrEditingPreset != null || ocrEditingNew) {
        val profile = ocrEditingProfile
        val preset = ocrEditingPreset
        ProviderEditDialog(
            categoryTitle = "OCR 供应商",
            presets = ocrPresets,
            initialProfile = profile,
            initialPresetId = profile?.presetId ?: preset?.id ?: "custom",
            initialName = profile?.name ?: preset?.name ?: "",
            initialBase = profile?.baseUrl ?: preset?.baseUrl ?: "",
            initialModel = profile?.model ?: "",
            initialKey = ocrEditingKey,
            initialTemperature = 0.2f,
            initialPromptMode = profile?.promptMode ?: "auto",
            showTemperature = false,
            showPromptMode = true,
            canDelete = profile != null,
            onDismiss = { closeOcrEditor() },
            onSave = { name, presetId, base, model, key, _, promptMode ->
                val settings = ToolSettings(presetId = presetId, baseUrl = base.trim(), model = model.trim(), promptMode = promptMode)
                if (profile != null) {
                    vm.updateOcrProfile(profile.id, name, settings, key)
                    vm.activateOcrProfile(profile.id)
                } else {
                    vm.saveOcrProfileAsNew(name, settings, key)
                }
                closeOcrEditor()
            },
            onDelete = if (profile != null) {
                { vm.deleteOcrProfile(profile.id); closeOcrEditor() }
            } else null,
            onTest = null,
            sharedKeys = buildList {
                state.aiProfiles.forEach { p ->
                    val k = vm.getProviderKey("ai", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("AI 助手 · ${p.name}", p.presetId, p.baseUrl, k))
                }
                state.ocrProfiles.filter { it.id != profile?.id }.forEach { p ->
                    val k = vm.getProviderKey("ocr", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("OCR · ${p.name}", p.presetId, p.baseUrl, k))
                }
                state.voiceProfiles.forEach { p ->
                    val k = vm.getProviderKey("voice", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("语音 · ${p.name}", p.presetId, p.baseUrl, k))
                }
            },
        )
    }

    if (voiceEditingProfile != null || voiceEditingPreset != null || voiceEditingNew) {
        val profile = voiceEditingProfile
        val preset = voiceEditingPreset
        ProviderEditDialog(
            categoryTitle = "语音供应商",
            presets = voicePresets,
            initialProfile = profile,
            initialPresetId = profile?.presetId ?: preset?.id ?: "custom",
            initialName = profile?.name ?: preset?.name ?: "",
            initialBase = profile?.baseUrl ?: preset?.baseUrl ?: "",
            initialModel = profile?.model ?: "",
            initialKey = voiceEditingKey,
            initialTemperature = 0.2f,
            initialPromptMode = "auto",
            showTemperature = false,
            showPromptMode = false,
            canDelete = profile != null,
            onDismiss = { closeVoiceEditor() },
            onSave = { name, presetId, base, model, key, _, _ ->
                val settings = ToolSettings(presetId = presetId, baseUrl = base.trim(), model = model.trim())
                val cleanedKey = if (presetId == "system") "" else key
                if (profile != null) {
                    vm.updateVoiceProfile(profile.id, name, settings, cleanedKey)
                    vm.activateVoiceProfile(profile.id)
                } else {
                    vm.saveVoiceProfileAsNew(name, settings, cleanedKey)
                }
                closeVoiceEditor()
            },
            onDelete = if (profile != null) {
                { vm.deleteVoiceProfile(profile.id); closeVoiceEditor() }
            } else null,
            onTest = null,
            sharedKeys = buildList {
                state.aiProfiles.forEach { p ->
                    val k = vm.getProviderKey("ai", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("AI 助手 · ${p.name}", p.presetId, p.baseUrl, k))
                }
                state.ocrProfiles.forEach { p ->
                    val k = vm.getProviderKey("ocr", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("OCR · ${p.name}", p.presetId, p.baseUrl, k))
                }
                state.voiceProfiles.filter { it.id != profile?.id }.forEach { p ->
                    val k = vm.getProviderKey("voice", p.id)
                    if (k.isNotBlank()) add(SavedProviderKey("语音 · ${p.name}", p.presetId, p.baseUrl, k))
                }
            },
        )
    }
}

private data class ProviderOption(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val note: String,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderListSection(
    profiles: List<ProviderProfile>,
    activeId: String,
    commonPresets: List<ProviderOption>,
    icon: ImageVector,
    isConfigured: (ProviderProfile) -> Boolean,
    configuredSubtitle: (ProviderProfile) -> String,
    presetSubtitle: (ProviderOption) -> String,
    onEditProfile: (ProviderProfile) -> Unit,
    onEditPreset: (ProviderOption) -> Unit,
    onAddNew: () -> Unit,
) {
    val configuredProfiles = profiles.filter(isConfigured)
    val hiddenProfilesByPreset = profiles.filterNot(isConfigured).associateBy { it.presetId }
    val sortedProfiles = configuredProfiles.sortedWith(
        compareByDescending<ProviderProfile> { it.id == activeId }.thenBy { it.name.lowercase() }
    )
    if (sortedProfiles.isNotEmpty()) {
        Text("已配置（点击修改 / 切换）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            sortedProfiles.forEach { profile ->
                val active = profile.id == activeId
                ProviderRow(
                    title = profile.name.ifBlank { profile.model.ifBlank { "未命名配置" } },
                    subtitle = configuredSubtitle(profile),
                    badge = if (active) "当前使用" else "已配置",
                    highlighted = active,
                    configured = true,
                    icon = icon,
                    onClick = { onEditProfile(profile) },
                )
            }
        }
    }
    val configuredPresetIds = configuredProfiles.map { it.presetId }.toSet()
    val unconfigured = commonPresets.filter { it.id !in configuredPresetIds }
    if (unconfigured.isNotEmpty()) {
        Text("常见服务商（点击添加配置）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            unconfigured.forEach { preset ->
                val existingHidden = hiddenProfilesByPreset[preset.id]
                ProviderRow(
                    title = preset.name,
                    subtitle = presetSubtitle(preset),
                    badge = "未配置",
                    highlighted = false,
                    configured = false,
                    icon = icon,
                    onClick = { if (existingHidden != null) onEditProfile(existingHidden) else onEditPreset(preset) },
                )
            }
        }
    }
    OutlinedButton(
        onClick = onAddNew,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("＋ 新增配置") }
}

@Composable
private fun ProviderRow(
    title: String,
    subtitle: String,
    badge: String,
    highlighted: Boolean,
    configured: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
        modifier = Modifier.fillMaxWidth().pressScale().liquidGlassLens(RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = if (configured) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (configured) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (highlighted) {
                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) {
                            Text("当前", modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                badge,
                style = MaterialTheme.typography.labelSmall,
                color = if (configured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderEditDialog(
    categoryTitle: String,
    presets: List<ProviderOption>,
    initialProfile: ProviderProfile?,
    initialPresetId: String,
    initialName: String,
    initialBase: String,
    initialModel: String,
    initialKey: String,
    initialTemperature: Float,
    initialPromptMode: String,
    showTemperature: Boolean,
    showPromptMode: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, presetId: String, base: String, model: String, key: String, temperature: Float, promptMode: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onTest: (suspend (presetId: String, base: String, model: String, key: String, temperature: Float) -> String)? = null,
    sharedKeys: List<SavedProviderKey> = emptyList(),
) {
    val scope = rememberCoroutineScope()
    var presetId by remember { mutableStateOf(initialPresetId) }
    var name by remember { mutableStateOf(initialName) }
    var baseUrl by remember { mutableStateOf(initialBase) }
    var model by remember { mutableStateOf(initialModel) }
    var apiKey by remember { mutableStateOf(initialKey) }
    var showKey by remember { mutableStateOf(false) }
    var temperature by remember { mutableStateOf(initialTemperature) }
    var promptMode by remember { mutableStateOf(initialPromptMode.ifBlank { "auto" }) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }
    var testOk by remember { mutableStateOf(false) }
    var showTutorial by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val isVoiceSystem = presetId == "system" && presets.none { it.id == "deepseek-ocr" } // voice preset "system" only exists for voice
    val requiresEndpoint = !isVoiceSystem
    val validationOk = if (!requiresEndpoint) true else baseUrl.isNotBlank() && model.isNotBlank()
    val currentPreset = presets.firstOrNull { it.id == presetId }
    val deepSeekSelected = OnlineOcrClient.isDeepSeekOcr(ToolSettings(presetId, baseUrl, model, promptMode))
    // Common provider presets already fix the platform: do not ask the user to pick a preset again.
    // The provider picker is only shown when adding a brand-new custom configuration.
    val showPresetPicker = initialProfile == null && initialPresetId == "custom"
    val guide = ProviderGuides.forId(if (showPresetPicker) presetId else (initialProfile?.presetId ?: initialPresetId))
    val recommendedModels = (guide.recommendedModels + listOfNotNull(currentPreset?.model?.takeIf { it.isNotBlank() })).distinct()
    val matchingSharedKeys = sharedKeys.filter { it.key.isNotBlank() && ProviderGuides.samePlatform(presetId, baseUrl, it.presetId, it.baseUrl) }
    // Built-in system speech recognition cannot be deleted (otherwise it could not be re-added from the provider list).
    val deletable = onDelete != null && canDelete && !isVoiceSystem

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$categoryTitle · ${if (initialProfile == null) "新增配置" else "修改配置"}") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (initialProfile != null && deletable && onDelete != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("已保存的供应商配置", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(
                            onClick = { confirmDelete = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(4.dp))
                            Text("删除配置", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                if (showPresetPicker) {
                    Text("服务商", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { preset ->
                            SelectChip(preset.name, presetId == preset.id, onClick = {
                                val wasDefaultName = name.isBlank() || presets.any { it.name == name }
                                presetId = preset.id
                                if (preset.baseUrl.isNotBlank()) baseUrl = preset.baseUrl
                                else if (preset.id == "custom") baseUrl = ""
                                // Recommended models are suggestions only; leave the field for the user to fill.
                                model = ""
                                if (wasDefaultName) name = preset.name
                                if (preset.id == "system") { baseUrl = ""; model = ""; apiKey = "" }
                                testResult = ""
                            })
                        }
                    }
                } else {
                    val providerLabel = currentPreset?.name ?: initialProfile?.name?.ifBlank { "已保存配置" } ?: "自定义"
                    Text("服务商：$providerLabel", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (currentPreset != null && currentPreset.note.isNotBlank()) {
                    Text(currentPreset.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (guide.keyUrl.isNotBlank() || guide.docsUrl.isNotBlank() || guide.tutorial.isNotBlank()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (guide.keyUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { runCatching { uriHandler.openUri(guide.keyUrl) } },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) { Text("获取 API Key", style = MaterialTheme.typography.labelMedium) }
                        }
                        if (guide.docsUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { runCatching { uriHandler.openUri(guide.docsUrl) } },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) { Text("平台文档", style = MaterialTheme.typography.labelMedium) }
                        }
                        if (guide.tutorial.isNotBlank()) {
                            TextButton(
                                onClick = { showTutorial = !showTutorial },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) { Text(if (showTutorial) "收起教程" else "配置教程", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    if (showTutorial && guide.tutorial.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                guide.tutorial,
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("配置名称") },
                    placeholder = { Text("例如：DeepSeek 官方 / 实验室代理") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
                if (requiresEndpoint) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it; testResult = "" },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("接口地址 Base URL") },
                        placeholder = { Text("https://api.deepseek.com/v1") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        supportingText = { Text(if (showTemperature) "程序会自动拼接 /chat/completions" else "填到 /v1 即可，程序会拼接对应接口路径") },
                    )
                    if (recommendedModels.isNotEmpty()) {
                        Text("推荐模型（点击填入，可自行修改）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            recommendedModels.forEach { rec ->
                                SelectChip(rec, model == rec, onClick = { model = rec; testResult = "" })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it; testResult = "" },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (showTemperature) "模型名称" else "视觉/语音模型名称") },
                        placeholder = { Text(if (recommendedModels.isNotEmpty()) "推荐：${recommendedModels.first()}（可自行填写平台其他模型）" else "请填写平台支持的模型名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it; testResult = "" },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("API Key") },
                        placeholder = { Text("sk-…（本地 vLLM 可留空）") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "隐藏" else "显示") } },
                        supportingText = { Text("每个供应商配置独立使用 Android Keystore（AES-GCM）加密保存，不写入备份、不随同步上传。") },
                    )
                    if (matchingSharedKeys.isNotEmpty()) {
                        matchingSharedKeys.forEach { saved ->
                            val same = apiKey == saved.key
                            val masked = if (saved.key.length > 8) saved.key.take(4) + "••••" + saved.key.takeLast(4) else "••••••"
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        if (same) "已使用与「${saved.label}」相同的 API Key（$masked）。"
                                        else "检测到「${saved.label}」已保存同一平台的 API Key（$masked）。同一平台通常共用同一个 API Key，可直接使用。",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    if (!same) {
                                        OutlinedButton(
                                            onClick = { apiKey = saved.key; testResult = "" },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) { Text("粘贴「${saved.label}」的 API Key", style = MaterialTheme.typography.labelMedium) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (showTemperature) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("创造性（temperature）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(String.format(Locale.US, "%.1f", temperature), style = MaterialTheme.typography.labelMedium)
                    }
                    Slider(
                        value = temperature,
                        onValueChange = { temperature = (kotlin.math.round(it * 10f) / 10f).coerceIn(0f, 1f) },
                        valueRange = 0f..1f,
                        steps = 9,
                    )
                    Text("建议 0.1–0.3：输出更稳定；过高可能降低 JSON 结构化结果的可靠性。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (showPromptMode && deepSeekSelected) {
                    Text("DeepSeek-OCR 官方提示词模式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectChip("自动（Markdown）", promptMode == "auto", onClick = { promptMode = "auto" })
                        SelectChip("Free OCR（纯文本）", promptMode == "free", onClick = { promptMode = "free" })
                        SelectChip("Convert to markdown", promptMode == "markdown", onClick = { promptMode = "markdown" })
                    }
                    Text(
                        "按 DeepSeek-OCR 官方模型卡：temperature=0，使用 “\\nFree OCR. ” 或 “\\n<|grounding|>Convert the document to markdown. ”；自动模式默认版面 Markdown 并清理 grounding 标记。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onTest != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                testing = true
                                testResult = ""
                                scope.launch {
                                    val result = runCatching { onTest(presetId, baseUrl, model, apiKey, temperature) }
                                    result.onSuccess { testOk = true; testResult = "连接成功，模型回复：${it.trim().take(60)}" }
                                        .onFailure { testOk = false; testResult = "连接失败：${it.message ?: "未知错误"}" }
                                    testing = false
                                }
                            },
                            enabled = !testing && validationOk,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            if (testing) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (testing) "测试中…" else "测试连接")
                        }
                    }
                    if (testResult.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (testOk) SuccessColor().copy(alpha = 0.12f) else CriticalContainer(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(testResult, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = if (testOk) SuccessColor() else CriticalColor())
                        }
                    }
                }
                if (deletable && onDelete != null) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text("删除此供应商配置", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, presetId, baseUrl, model, apiKey, temperature, promptMode) },
                enabled = validationOk,
                shape = RoundedCornerShape(12.dp),
            ) { Text(if (initialProfile == null) "添加并保存" else "保存修改") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除此供应商配置？") },
            text = { Text("将删除「${name.ifBlank { "该配置" }}」及其在本机保存的 API Key，删除后无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyncDetail(vm: AppViewModel, state: AppState) {
    val initial = state.syncConfig
    var provider by rememberSaveable { mutableStateOf(initial.provider) }
    var webdavUrl by rememberSaveable { mutableStateOf(initial.webdavUrl) }
    var webdavUser by rememberSaveable { mutableStateOf(initial.webdavUsername) }
    var remoteDir by rememberSaveable { mutableStateOf(initial.remoteDir) }
    var s3Endpoint by rememberSaveable { mutableStateOf(initial.s3Endpoint) }
    var s3Region by rememberSaveable { mutableStateOf(initial.s3Region) }
    var s3Bucket by rememberSaveable { mutableStateOf(initial.s3Bucket) }
    var s3Prefix by rememberSaveable { mutableStateOf(initial.s3Prefix) }
    var s3PathStyle by rememberSaveable { mutableStateOf(initial.s3PathStyle) }
    var syncRecords by rememberSaveable { mutableStateOf(initial.syncRecords) }
    var syncSettings by rememberSaveable { mutableStateOf(initial.syncSettings) }
    var syncApiKeys by rememberSaveable { mutableStateOf(initial.syncApiKeys) }
    var syncAiUsage by rememberSaveable { mutableStateOf(initial.syncAiUsage) }
    var autoSync by rememberSaveable { mutableStateOf(initial.autoSync) }
    var webdavPassword by remember { mutableStateOf("") }
    var s3AccessKey by remember { mutableStateOf("") }
    var s3SecretKey by remember { mutableStateOf("") }
    var showSecrets by rememberSaveable { mutableStateOf(false) }

    fun currentConfig() = SyncConfig(
        provider = provider,
        webdavUrl = webdavUrl,
        webdavUsername = webdavUser,
        remoteDir = remoteDir,
        s3Endpoint = s3Endpoint,
        s3Region = s3Region,
        s3Bucket = s3Bucket,
        s3Prefix = s3Prefix,
        s3PathStyle = s3PathStyle,
        syncRecords = syncRecords,
        syncSettings = syncSettings,
        syncApiKeys = syncApiKeys,
        syncAiUsage = syncAiUsage,
        autoSync = autoSync,
    )

    fun validate(): String? = when (provider) {
        "webdav" -> when {
            webdavUrl.isBlank() -> "请填写 WebDAV 服务器地址"
            webdavUser.isBlank() -> "请填写 WebDAV 用户名"
            webdavPassword.isBlank() && !state.webdavPasswordSaved -> "请填写 WebDAV 密码或应用专用密码"
            else -> null
        }
        "s3" -> when {
            s3Endpoint.isBlank() -> "请填写 S3 服务端点（Endpoint）"
            s3Bucket.isBlank() -> "请填写 S3 存储桶（Bucket）"
            s3AccessKey.isBlank() && !state.s3SecretSaved -> "请填写 S3 Access Key"
            s3SecretKey.isBlank() && !state.s3SecretSaved -> "请填写 S3 Secret Key"
            else -> null
        }
        else -> "请选择同步方式（WebDAV 或 S3 兼容存储）"
    }

    fun persist(): Boolean {
        val error = validate()
        if (error != null) {
            vm.showMessage(error)
            return false
        }
        if (!syncRecords && !syncSettings && !syncAiUsage) {
            vm.showMessage("请至少勾选「同步病历」「同步设置」或「同步 AI 用量」")
            return false
        }
        vm.saveSyncSetup(
            currentConfig(),
            webdavPassword.takeIf { it.isNotEmpty() },
            s3AccessKey.takeIf { it.isNotBlank() },
            s3SecretKey.takeIf { it.isNotBlank() },
        )
        webdavPassword = ""
        s3AccessKey = ""
        s3SecretKey = ""
        return true
    }

    SettingsCard(title = "同步方式", subtitle = "将病历与可同步设置备份到你自己的 WebDAV 或 S3 兼容存储") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectChip("不使用同步", provider == "none", onClick = { provider = "none" })
            SelectChip("WebDAV", provider == "webdav", onClick = { provider = "webdav" })
            SelectChip("S3 兼容存储", provider == "s3", onClick = { provider = "s3" })
        }
        Text(
            "同步在远端保存 records.json（全部病历）、settings.json（外观、AI 接口、OCR/语音、更新渠道、同步配置等）与 ai-usage.json（AI 使用统计，按设备分别记录并跨设备汇总），以及删除墓碑 deleted.json。同步采用「较新版本优先」合并：同一病历按更新时间保留较新版本，不会自动删除远端病历。同步密码/密钥只保存在本机；API Key 默认不同步，可在下方开启「同步 API Key」后随设置一起同步。AI 使用统计仅含调用次数、字符量、耗时与设备名称/平台，不含提问/回复正文或 Key。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (provider == "webdav") {
            OutlinedTextField(webdavUrl, { webdavUrl = it }, Modifier.fillMaxWidth(), label = { Text("WebDAV 服务器地址 *") }, placeholder = { Text("https://dav.example.com/dav") }, singleLine = true, shape = RoundedCornerShape(12.dp), supportingText = { Text("坚果云：https://dav.jianguoyun.com/dav/ ；Nextcloud：…/remote.php/dav/files/用户名") })
            OutlinedTextField(webdavUser, { webdavUser = it }, Modifier.fillMaxWidth(), label = { Text("用户名 *") }, singleLine = true, shape = RoundedCornerShape(12.dp))
            OutlinedTextField(
                webdavPassword,
                { webdavPassword = it },
                Modifier.fillMaxWidth(),
                label = { Text("密码 / 应用专用密码") },
                placeholder = { Text(if (state.webdavPasswordSaved) "已保存，留空保持不变" else "请输入密码") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                supportingText = { Text(if (state.webdavPasswordSaved) "密码已加密保存（Android Keystore）。如需修改请重新输入。" else "密码将使用 Android Keystore 加密保存在本机。") },
            )
            OutlinedTextField(remoteDir, { remoteDir = it }, Modifier.fillMaxWidth(), label = { Text("远程目录") }, placeholder = { Text("easycase-sync") }, singleLine = true, shape = RoundedCornerShape(12.dp))
        }
        if (provider == "s3") {
            OutlinedTextField(s3Endpoint, { s3Endpoint = it }, Modifier.fillMaxWidth(), label = { Text("服务端点 Endpoint *") }, placeholder = { Text("s3.bitiful.net") }, singleLine = true, shape = RoundedCornerShape(12.dp), supportingText = { Text("缤纷云填 s3.bitiful.net；也可填自建 MinIO 等 S3 兼容服务地址（支持 https:// 前缀）") })
            OutlinedTextField(s3Region, { s3Region = it }, Modifier.fillMaxWidth(), label = { Text("区域 Region") }, placeholder = { Text("cn-east-1") }, singleLine = true, shape = RoundedCornerShape(12.dp))
            OutlinedTextField(s3Bucket, { s3Bucket = it }, Modifier.fillMaxWidth(), label = { Text("存储桶 Bucket *") }, singleLine = true, shape = RoundedCornerShape(12.dp))
            OutlinedTextField(s3Prefix, { s3Prefix = it }, Modifier.fillMaxWidth(), label = { Text("前缀 Prefix") }, placeholder = { Text("easycase-sync") }, singleLine = true, shape = RoundedCornerShape(12.dp))
            OutlinedTextField(
                s3AccessKey,
                { s3AccessKey = it },
                Modifier.fillMaxWidth(),
                label = { Text("Access Key") },
                placeholder = { Text(if (state.s3SecretSaved) "已保存，留空保持不变" else "Access Key") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            OutlinedTextField(
                s3SecretKey,
                { s3SecretKey = it },
                Modifier.fillMaxWidth(),
                label = { Text("Secret Key") },
                placeholder = { Text(if (state.s3SecretSaved) "已保存，留空保持不变" else "Secret Key") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                supportingText = { Text("Access Key / Secret Key 使用 Android Keystore 加密保存在本机，不会上传到同步文件。") },
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("兼容路径风格（Path-style）", style = MaterialTheme.typography.bodyMedium)
                    Text("适用于自建 MinIO 或未配置虚拟主机域名的 S3 兼容服务；缤纷云/AWS 保持关闭。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LiquidGlassSwitch(checked = s3PathStyle, onCheckedChange = { s3PathStyle = it })
            }
            if (s3AccessKey.isNotBlank() || s3SecretKey.isNotBlank()) {
                TextButton(onClick = { showSecrets = !showSecrets }) { Text(if (showSecrets) "隐藏密钥" else "显示密钥") }
            }
        }
        if (provider != "none") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("同步病历", style = MaterialTheme.typography.bodyMedium)
                    Text("上传并合并全部病历记录（records.json）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LiquidGlassSwitch(checked = syncRecords, onCheckedChange = { syncRecords = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("同步设置", style = MaterialTheme.typography.bodyMedium)
                    Text("外观主题、AI 接口配置（不含 Key）、更新渠道等（settings.json）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LiquidGlassSwitch(checked = syncSettings, onCheckedChange = { syncSettings = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("同步 AI 使用统计", style = MaterialTheme.typography.bodyMedium)
                    Text("跨设备汇总 AI 调用次数、字符量、耗时与使用设备情况（ai-usage.json，不含提问/回复正文或 Key）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LiquidGlassSwitch(checked = syncAiUsage, onCheckedChange = { syncAiUsage = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("同步设置时包含 API Key", style = MaterialTheme.typography.bodyMedium)
                    Text("开启后 AI / 在线 OCR / 语音转写的 API Key 会以明文写入远端 settings.json，方便其他设备拉取后直接可用；请确保远端存储空间私密。关闭时仅同步非密钥设置。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LiquidGlassSwitch(checked = syncApiKeys, onCheckedChange = { syncApiKeys = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("启动时自动同步", style = MaterialTheme.typography.bodyMedium)
                    Text("打开应用后自动执行一次双向同步（静默进行，不打断使用）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LiquidGlassSwitch(checked = autoSync, onCheckedChange = { autoSync = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { persist(); vm.showMessage("同步设置已保存") }, shape = RoundedCornerShape(12.dp)) { Text("保存设置") }
                OutlinedButton(onClick = { if (persist()) vm.testSync() }, enabled = !state.syncBusy, shape = RoundedCornerShape(12.dp)) { Text("测试连接") }
            }
            Button(
                onClick = { if (persist()) vm.syncNow(manual = true) },
                enabled = !state.syncBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                if (state.syncBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("正在同步…")
                } else {
                    Text("立即同步")
                }
            }
        }
        if (state.syncMessage.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = SuccessColor().copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
                Text(state.syncMessage, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = SuccessColor())
            }
        }
        if (state.syncError.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                Text(state.syncError, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = CriticalColor())
            }
        }
        if (state.lastSyncAt.isNotBlank()) {
            Text("上次同步：${state.lastSyncAt.take(19).replace('T', ' ')} UTC", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OnlineRecordsSection(vm, state)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "隐私与安全提示：同步文件包含患者姓名、住址、医院、床号等病历信息，请使用你信任的存储空间并优先选择 HTTPS；建议开启服务端加密并定期导出本地备份。同步密码/密钥不会写入同步文件；若开启「同步设置时包含 API Key」，API Key 将以明文存入远端 settings.json。",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Data management / Update / Terms / About
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataDetail(vm: AppViewModel, state: AppState, onExportBackup: () -> Unit, onImport: () -> Unit) {
    SettingsCard(title = "数据管理", subtitle = "本机共保存 ${state.records.size} 份病历") {
        Text(
            "备份文件包含全部病历及患者信息，请妥善保管。导出的「病历文件」可在 Android 与 Windows 端之间互相导入，同一病历按更新时间保留较新版本。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onExportBackup, shape = RoundedCornerShape(12.dp)) { Text("导出全部备份") }
            OutlinedButton(onClick = onImport, shape = RoundedCornerShape(12.dp)) { Text("导入病历 / 备份") }
        }
        Text(
            "病历默认保存在应用私有目录，卸载应用或清除数据会删除本机病历，请定期备份。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateDetail(vm: AppViewModel, state: AppState) {
    var showCurrentNotes by remember { mutableStateOf(false) }
    var versionTaps by remember { mutableStateOf(0) }
    var firstTapAt by remember { mutableStateOf(0L) }
    SettingsCard(title = "版本与更新", subtitle = "当前版本 ${AppVersion.display}") {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                    val now = SystemClock.elapsedRealtime()
                    if (now - firstTapAt > 3500L) {
                        firstTapAt = now
                        versionTaps = 0
                    }
                    versionTaps++
                    if (versionTaps >= 5) {
                        versionTaps = 0
                        firstTapAt = 0L
                        if (state.developerMode) vm.showMessage("开发者模式已开启") else vm.setDeveloperMode(true)
                    }
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    "当前版本：v${AppVersion.display}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (state.developerMode) {
                    Icon(
                        Icons.Rounded.Build,
                        contentDescription = "开发者模式",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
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
        Text("下载源", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectChip("自动选择（默认）", state.updateSource == "auto", onClick = { vm.setUpdateSource("auto") })
            SelectChip("缤纷云 S3", state.updateSource == "s3", onClick = { vm.setUpdateSource("s3") })
            SelectChip("GitHub", state.updateSource == "github", onClick = { vm.setUpdateSource("github") })
        }
        Text(
            when (state.updateSource) {
                "s3" -> "使用缤纷云 S3 镜像下载更新包；国内访问通常更快。"
                "github" -> "使用 GitHub Release 资产下载更新包；若镜像不可用时自动回退。"
                else -> "自动选择发布页返回的主下载源（通常为缤纷云 S3，失败时可手动切换 GitHub）。"
            },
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
            LiquidGlassSwitch(checked = state.autoCheckUpdate, onCheckedChange = { vm.setAutoCheckUpdate(it) })
        }
        OutlinedButton(onClick = { showCurrentNotes = true }, shape = RoundedCornerShape(12.dp)) {
            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("查看当前版本更新内容")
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
    if (showCurrentNotes) {
        AlertDialog(
            onDismissRequest = { showCurrentNotes = false },
            title = { Text("当前版本更新内容") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    SelectionContainer {
                        Text(AppVersion.currentReleaseNotes, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCurrentNotes = false }) { Text("关闭") } },
        )
    }
}

@Composable
private fun LogsDetail(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var logText by remember { mutableStateOf("") }
    var refreshKey by remember { mutableStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }

    LaunchedEffect(refreshKey) {
        logText = withContext(Dispatchers.IO) { AppLog.readRecent(60_000) }
    }

    SettingsCard(title = "运行日志", subtitle = "记录设备信息、运行状态与用户操作；姓名、手机号、身份证号、API Key、密码、Token 与病历正文等敏感信息已自动脱敏") {
        Text(
            "日志保存在应用私有目录 logs/，按天写入并自动轮转（单文件 2 MB，最多保留 7 个文件）。此处仅显示最近约 60 KB，完整日志可导出为 txt 文件。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { refreshKey++ }, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("刷新")
            }
            OutlinedButton(onClick = {
                FileIo.copyText(context, "易病历运行日志", if (logText.isBlank()) AppLog.exportText() else logText)
                AppLog.action("log_copy", "chars=${logText.length}")
                vm.showMessage("日志已复制到剪贴板")
            }, shape = RoundedCornerShape(12.dp)) { Text("复制") }
            OutlinedButton(onClick = {
                AppLog.action("log_share", "chars=${logText.length}")
                FileIo.shareText(context, "易病历运行日志", AppLog.exportText())
            }, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("分享")
            }
            OutlinedButton(enabled = !exporting, onClick = {
                exporting = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val name = "easycase-log-${RecordEngine.stampForFile()}.txt"
                            FileIo.saveToDownloads(context, name, "text/plain", AppLog.exportText().toByteArray(Charsets.UTF_8))
                        }
                    }
                    exporting = false
                    result.onSuccess {
                        AppLog.action("log_export", "path=$it")
                        vm.showMessage("日志已导出到 $it")
                    }.onFailure {
                        AppLog.error("AppLog", "export failed", it)
                        vm.showMessage("导出失败：${it.message ?: "无法写入文件"}")
                    }
                }
            }, shape = RoundedCornerShape(12.dp)) { Text(if (exporting) "导出中…" else "导出 txt") }
            OutlinedButton(onClick = { confirmClear = true }, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("清空")
            }
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionContainer {
                Text(
                    text = logText.ifBlank { "暂无日志记录，点击「刷新」查看。" },
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空运行日志？") },
            text = { Text("将删除本机全部历史运行日志，清空后会重新记录一条操作日志。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    AppLog.clear()
                    AppLog.action("log_clear")
                    refreshKey++
                    vm.showMessage("运行日志已清空")
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun TermsDetail(state: AppState) {
    if (state.termsDoc.version.isBlank()) {
        SettingsCard(title = "使用条款", subtitle = "未找到条款文件") {
            Text("未找到内置的用户使用条款文件，请重新安装应用。", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    TermsBody(state.termsDoc, scrollable = false)
}

@Suppress("DEPRECATION")
private fun buildDiagnostics(context: android.content.Context, state: AppState): String {
    val dm = context.resources.displayMetrics
    val logsDir = File(context.filesDir, "logs")
    val logFiles = logsDir.listFiles().orEmpty()
    val logBytes = logFiles.sumOf { it.length() }
    val attachments = state.records.sumOf { it.attachments.size }
    val pkgInfo = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }.getOrNull()
    val customTemplates = state.catalog.templates.count { t -> t.sections.any { it.id.startsWith("custom.") } }
    return buildString {
        appendLine("【应用】")
        appendLine("版本：${AppVersion.display}（name=${AppVersion.name} build=${AppVersion.buildNumber}）")
        appendLine("包名：${context.packageName} · versionCode=${pkgInfo?.versionCode ?: -1}")
        appendLine("更新渠道：${state.updateChannel} · 自动检查=${state.autoCheckUpdate} · 检查中=${state.updateChecking} · 错误=${state.updateError.ifBlank { "无" }}")
        appendLine()
        appendLine("【设备】")
        appendLine("制造商/品牌：${Build.MANUFACTURER} / ${Build.BRAND}")
        appendLine("机型：${Build.MODEL}（${Build.DEVICE}）")
        appendLine("Android：${Build.VERSION.RELEASE}（SDK ${Build.VERSION.SDK_INT}）")
        appendLine("ABI：${Build.SUPPORTED_ABIS.joinToString(",")}")
        appendLine("屏幕：${dm.widthPixels}×${dm.heightPixels} px · density=${dm.density} · ${dm.xdpi.toInt()}×${dm.ydpi.toInt()} dpi")
        appendLine("OLED 检测：${state.oledDetected} · 纯黑模式：${state.pureBlackMode}")
        appendLine()
        appendLine("【外观】")
        appendLine("主题：${state.themeMode} · 主题色：${state.themeColor} · 材质：${state.glassStyle}")
        appendLine("动画：${state.animationsEnabled} · 导航样式：${state.navRailStyle} · 导航透明度：${state.navRailOpacity}")
        appendLine("悬浮位置：${"%.2f".format(Locale.US, state.navFloatingX)}, ${"%.2f".format(Locale.US, state.navFloatingY)}")
        appendLine()
        appendLine("【数据】")
        appendLine("病历：${state.records.size} 份 · 附件：$attachments 个 · 科室模板：${state.catalog.templates.size} 个（含自定义模块模板 $customTemplates 个）")
        appendLine("AI 配置：${state.aiProfiles.size} 个（当前 ${state.activeAiProfileId.ifBlank { "无" }}，模型 ${state.aiSettings.model}）")
        appendLine("OCR 配置：${state.ocrProfiles.size} 个（当前 ${state.ocrSettings.presetId}/${state.ocrSettings.model}）")
        appendLine("语音配置：${state.voiceProfiles.size} 个（当前 ${state.voiceSettings.presetId}）")
        appendLine("同步：${state.syncConfig.provider} · 病历=${state.syncConfig.syncRecords} 设置=${state.syncConfig.syncSettings} 用量=${state.syncConfig.syncAiUsage} 自动=${state.syncConfig.autoSync} · 上次=${state.lastSyncAt.ifBlank { "从未" }}")
        appendLine()
        appendLine("【存储】")
        appendLine("filesDir：${context.filesDir.absolutePath}")
        appendLine("日志目录：${logsDir.absolutePath}（${logFiles.size} 个文件，${logBytes / 1024} KB）")
        appendLine("条款：${state.termsDoc.version} · 已同意=${state.termsAccepted} · 开发者模式=${state.developerMode}")
    }
}

@Composable
private fun DeveloperDetail(vm: AppViewModel, state: AppState) {
    val context = LocalContext.current
    var refreshKey by remember { mutableStateOf(0) }
    val diagnostics = remember(
        refreshKey, state.oledDetected, state.themeMode, state.themeColor, state.glassStyle,
        state.animationsEnabled, state.navRailStyle, state.navRailOpacity, state.records.size,
        state.developerMode, state.updateChannel, state.updateError, state.lastSyncAt,
    ) { buildDiagnostics(context, state) }
    SettingsCard(title = "开发者模式", subtitle = "用于排查渲染、检测、更新与日志问题") {
        Text(
            "诊断信息已自动脱敏：不包含病历正文、患者信息、API Key、同步密码或登录凭据。分享前仍请自行检查。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                FileIo.copyText(context, "易病历诊断信息", diagnostics)
                vm.showMessage("诊断信息已复制到剪贴板")
            }, shape = RoundedCornerShape(12.dp)) { Text("复制诊断信息") }
            OutlinedButton(onClick = {
                FileIo.shareText(context, "易病历诊断信息", diagnostics)
            }, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("分享诊断信息")
            }
            OutlinedButton(onClick = { refreshKey++ }, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("刷新")
            }
        }
    }
    SettingsCard(title = "快捷排查工具", subtitle = "针对设备检测、渲染与日志的常用恢复操作") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.refreshOledDetection() }, shape = RoundedCornerShape(12.dp)) { Text("重新检测 OLED") }
            OutlinedButton(onClick = { vm.writeDevTestLog() }, shape = RoundedCornerShape(12.dp)) { Text("写入测试日志") }
            OutlinedButton(onClick = { vm.resetAppearanceDefaults() }, shape = RoundedCornerShape(12.dp)) { Text("恢复默认外观") }
            OutlinedButton(onClick = { vm.checkForUpdate(manual = true) }, enabled = !state.updateChecking, shape = RoundedCornerShape(12.dp)) {
                Text(if (state.updateChecking) "检查中…" else "强制检查更新")
            }
            OutlinedButton(onClick = { vm.setDeveloperMode(false) }, shape = RoundedCornerShape(12.dp)) { Text("关闭开发者模式") }
        }
    }
    SettingsCard(title = "诊断信息预览", subtitle = "设备、外观、数据与存储概况") {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionContainer {
                Text(
                    diagnostics,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun AboutDetail(state: AppState, vm: AppViewModel, onOpenTerms: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    var versionTaps by remember { mutableStateOf(0) }
    var firstTapAt by remember { mutableStateOf(0L) }
    val repoUrl = "https://github.com/TheTianQiong/EasyCaseForMedicalStudent"
    val releaseUrl = "https://release.878624.xyz/easycase"
    val issuesUrl = "https://github.com/TheTianQiong/EasyCaseForMedicalStudent/issues"
    val authorUrl = "https://github.com/TheTianQiong"
    SettingsCard(title = "关于易病历", subtitle = "EasyCase · Android v${AppVersion.display}") {
        Text(
            "面向医学生与规培医师的病历采集与质控训练工具：按科室模板采集病史、问诊清单与体格检查，内置规则自动检查，并可通过自备 API Key 使用 AI 审核、补全、润色、问答、智能问诊与现病史草拟。",
            style = MaterialTheme.typography.bodySmall,
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                    val now = SystemClock.elapsedRealtime()
                    if (now - firstTapAt > 3500L) {
                        firstTapAt = now
                        versionTaps = 0
                    }
                    versionTaps++
                    if (versionTaps >= 5) {
                        versionTaps = 0
                        firstTapAt = 0L
                        if (state.developerMode) vm.showMessage("开发者模式已开启") else vm.setDeveloperMode(true)
                    }
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    "当前版本：v${AppVersion.display}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (state.developerMode) {
                    Icon(
                        Icons.Rounded.Build,
                        contentDescription = "开发者模式",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        Text(
            "模板库版本：${state.catalog.updatedAt} · 共 ${state.catalog.templates.size} 个科室模板",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("项目信息", style = MaterialTheme.typography.titleSmall)
        Text(
            "项目名称：易病历 EasyCase（Android / Windows）\n项目仓库：$repoUrl\n发布页面：$releaseUrl\n问题反馈：$issuesUrl",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(repoUrl) } }, shape = RoundedCornerShape(12.dp)) { Text("GitHub 仓库") }
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(releaseUrl) } }, shape = RoundedCornerShape(12.dp)) { Text("发布页") }
            OutlinedButton(onClick = { runCatching { uriHandler.openUri(issuesUrl) } }, shape = RoundedCornerShape(12.dp)) { Text("问题反馈") }
        }
        Text("作者信息", style = MaterialTheme.typography.titleSmall)
        Text(
            "作者：TheTianQiong（天穹）\nGitHub 主页：$authorUrl",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { runCatching { uriHandler.openUri(authorUrl) } }, shape = RoundedCornerShape(12.dp)) { Text("作者 GitHub 主页") }
        OutlinedButton(onClick = onOpenTerms, shape = RoundedCornerShape(12.dp)) { Text("查看用户使用条款（${state.termsDoc.version}）") }
        Text(
            "已同意条款版本：${state.termsDoc.version}",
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

@Composable
fun SettingsCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth().liquidGlassLens(RoundedCornerShape(20.dp)),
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
