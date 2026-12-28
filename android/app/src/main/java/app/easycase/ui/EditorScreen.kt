@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.easycase.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.easycase.core.AppLog
import app.easycase.core.LogRedactor
import app.easycase.core.AiPrompts
import app.easycase.core.ConsultLog
import app.easycase.core.MedicalDocumentBuilder
import app.easycase.core.MedicalDocumentRenderer
import app.easycase.core.OcrHelper
import app.easycase.core.OcrPresets
import app.easycase.core.RecordEngine
import app.easycase.core.appendDictation
import app.easycase.data.AiReport
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.ChecklistItem
import app.easycase.data.FieldDef
import app.easycase.data.PatientInfo
import app.easycase.data.SectionDef
import app.easycase.data.Template
import app.easycase.data.TemplateProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun EditorScreen(vm: AppViewModel, state: AppState) {
    val record = state.current ?: return
    val template = state.catalog.templates.firstOrNull { it.id == record.templateId }
    if (template == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("未找到对应的科室模板：${record.templateId}", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { vm.goBack() }) { Text("返回病历列表") }
        }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progress = remember(record, template) { RecordEngine.progress(record, template) }
    val localReport = remember(record, template, state.catalog) { RecordEngine.localReport(record, template, state.catalog) }

    var uiTab by rememberSaveable(record.id) { mutableStateOf(0) }
    var showAi by rememberSaveable(record.id) { mutableStateOf(false) }
    var showExport by rememberSaveable(record.id) { mutableStateOf(false) }
    var showPreview by rememberSaveable(record.id) { mutableStateOf(false) }
    var patientExpanded by rememberSaveable(record.id) { mutableStateOf(true) }
    var guideOpen by remember(record.id) { mutableStateOf(record.values["hpi.story"].isNullOrBlank()) }
    var pendingHpi by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val checklistState = rememberLazyListState()
    var pendingExport by remember { mutableStateOf("") }

    // ---- Photo OCR state (offline ML Kit Chinese OCR → editable text → AI organize) ----
    var showOcr by rememberSaveable(record.id) { mutableStateOf(false) }
    var ocrText by remember { mutableStateOf("") }
    var ocrBusy by remember { mutableStateOf(false) }
    var ocrError by remember { mutableStateOf("") }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    var pendingOcrUri by remember { mutableStateOf<Uri?>(null) }
    var ocrEngine by rememberSaveable(record.id) { mutableStateOf("offline") } // offline | online
    var lastOcrUri by remember { mutableStateOf<Uri?>(null) }
    var lastOcrEngine by remember { mutableStateOf("") }

    fun runOcr(uri: Uri, engine: String = ocrEngine) {
        AppLog.action("ocr_start", "engine=$engine record=${LogRedactor.shortId(record.id)}")
        ocrBusy = true
        ocrError = ""
        ocrText = ""
        showOcr = true
        lastOcrUri = uri
        lastOcrEngine = engine
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (engine == "online") vm.recognizeOnline(context, uri) else OcrHelper.recognize(context, uri)
                }
            }
            ocrBusy = false
            result.onSuccess { text ->
                AppLog.info("OCR", "finish engine=$engine chars=${text.length}")
                if (text.isBlank()) ocrError = "未识别到文字，请确保照片清晰、文字尽量水平、光线充足后重试。"
                else ocrText = text
            }.onFailure {
                AppLog.error("OCR", "failed engine=$engine", it)
                ocrError = "文字识别失败：${it.message ?: "请重试"}"
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = cameraFile
        if (ok && file != null && file.exists()) pendingOcrUri = Uri.fromFile(file)
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pendingOcrUri = uri
    }
    LaunchedEffect(pendingOcrUri) {
        val uri = pendingOcrUri
        if (uri != null) {
            pendingOcrUri = null
            runOcr(uri)
        }
    }

    fun openCamera() {
        try {
            val dir = File(context.cacheDir, "ocr").apply { mkdirs() }
            val file = File(dir, "ocr_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            cameraFile = file
            ocrError = ""
            showOcr = true
            AppLog.action("ocr_camera_open")
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            ocrError = "无法启动相机：${e.message ?: "未知错误"}。可改用「从相册选择」。"
            showOcr = true
        }
    }

    fun exportStandard(pdf: Boolean) {
        showExport = false
        val rec = record
        val tpl = template
        val catalog = state.catalog
        AppLog.action("export_standard_start", "format=${if (pdf) "pdf" else "png300"} record=${LogRedactor.shortId(rec.id)} template=${tpl.id}")
        vm.showMessage(if (pdf) "正在生成标准病历 PDF…" else "正在生成 300 DPI 高清病历图片…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val doc = MedicalDocumentBuilder.build(rec, tpl, catalog)
                    val pages = MedicalDocumentRenderer.pageCount(doc)
                    val bytes = if (pdf) MedicalDocumentRenderer.renderPdf(doc) else MedicalDocumentRenderer.renderPng(doc)
                    val who = rec.patient.name.trim().ifEmpty { "未命名" }.replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
                    val tplName = tpl.shortName.ifBlank { tpl.id }
                    val ext = if (pdf) "pdf" else "png"
                    val name = "易病历-${who}-${tplName}-${RecordEngine.stampForFile()}.$ext"
                    val path = FileIo.saveToDownloads(context, name, if (pdf) "application/pdf" else "image/png", bytes)
                    Triple(path, pages, bytes.size)
                }
            }
            result.onSuccess { (path, pages, size) ->
                AppLog.info("Export", "standard success format=${if (pdf) "pdf" else "png300"} pages=$pages bytes=$size")
                vm.showMessage("已保存到 $path（$pages 页，${if (pdf) "PDF" else "300 DPI"}，${"%.1f".format(size / 1024.0 / 1024.0)} MB）")
            }.onFailure {
                AppLog.error("Export", "standard failed format=${if (pdf) "pdf" else "png300"}", it)
                vm.showMessage("导出失败：${it.message ?: "未知错误"}")
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val text = pendingExport
            AppLog.action("export_saf_save_start", "chars=${text.length}")
            scope.launch {
                val ok = withContext(Dispatchers.IO) { FileIo.writeText(context, uri, text) }
                AppLog.info("Export", "saf save ok=$ok chars=${text.length}")
                vm.showMessage(if (ok) "已保存到所选位置" else "写入文件失败，请重试")
            }
        }
    }

    fun jumpToField(fieldId: String) {
        val sectionId = when {
            fieldId.startsWith("patient.") -> "patient"
            fieldId.isBlank() -> return
            else -> RecordEngine.locate(template, fieldId)?.first?.id ?: return
        }
        showAi = false
        uiTab = 0
        val listIndex = if (sectionId == "patient") {
            patientExpanded = true
            0
        } else {
            val idx = template.sections.indexOfFirst { it.id == sectionId }
            if (idx < 0) return else idx + 2
        }
        scope.launch {
            delay(300)
            listState.animateScrollToItem(listIndex)
        }
    }

    fun generateHpi() {
        val text = RecordEngine.composeHpi(record.values)
        if (text.isBlank()) {
            vm.showMessage("请先填写至少一项引导式采集内容")
            return
        }
        val current = record.values["hpi.story"]?.trim().orEmpty()
        if (current.isNotEmpty() && current != text) {
            pendingHpi = text
        } else {
            vm.generateHpi()
            vm.showMessage("已生成现病史草稿，请结合病情修改")
            guideOpen = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            navigationIcon = {
                IconButton(onClick = { vm.goBack() }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
                }
            },
            title = {
                Column {
                    Text(
                        record.patient.name.ifBlank { "未命名患者" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${template.name} · 必填 ${progress.requiredDone}/${progress.requiredTotal}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            },
            actions = {
                IconButton(onClick = {
                    AppLog.action("preview_open", "record=${LogRedactor.shortId(record.id)} template=${template.id}")
                    showPreview = true
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = "预览与分享")
                }
                val criticalCount = localReport.issues.count { it.severity == "critical" }
                IconButton(onClick = { showAi = true }) {
                    BadgedBox(badge = {
                        if (criticalCount > 0) {
                            Badge(containerColor = CriticalColor(), contentColor = Color.White) {
                                Text(criticalCount.toString())
                            }
                        }
                    }) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = "AI 助手",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
        )
        LinearProgressIndicator(
            progress = { progress.requiredRatio },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        TabRow(
            selectedTabIndex = uiTab,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            Tab(selected = uiTab == 0, onClick = { uiTab = 0 }, text = { Text("病历内容") })
            Tab(
                selected = uiTab == 1,
                onClick = { uiTab = 1 },
                text = { Text("问诊清单 ${progress.checklistDone}/${progress.checklistTotal}") },
            )
        }

        if (uiTab == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "patient") {
                    PatientCard(vm, record, state.catalog, progress, patientExpanded) {
                        patientExpanded = !patientExpanded
                    }
                }
                item(key = "quick-actions") {
                    QuickActions(
                        vm = vm,
                        record = record,
                        localReport = localReport,
                        hasKey = state.apiKey.isNotBlank(),
                        onExport = { showExport = true },
                        onOpenAi = { showAi = true },
                        onOcr = { ocrError = ""; showOcr = true },
                    )
                }
                itemsIndexed(template.sections, key = { _, s -> s.id }) { index, section ->
                    SectionCard(
                        vm = vm,
                        state = state,
                        section = section,
                        index = index,
                        record = record,
                        progress = progress,
                        guideOpen = guideOpen,
                        onToggleGuide = { guideOpen = !guideOpen },
                        onGenerateHpi = { generateHpi() },
                        onOpenConsult = { vm.openConsult() },
                    )
                }
                item(key = "editor-footer") {
                    Text(
                        "内容修改后自动保存 · 现病史可用「引导式采集」或「AI 智能问诊」成稿 · 右上角 ✨ 打开 AI 助手",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        } else {
            ChecklistPane(vm, template, record, checklistState)
        }
    }

    pendingHpi?.let { generated ->
        AlertDialog(
            onDismissRequest = { pendingHpi = null },
            title = { Text("替换现病史内容？") },
            text = { Text("现病史已有内容，合成草稿会覆盖当前文本。是否继续？") },
            confirmButton = {
                TextButton(onClick = {
                    vm.generateHpi()
                    vm.showMessage("已生成现病史草稿，请结合病情修改")
                    guideOpen = false
                    pendingHpi = null
                }) { Text("替换") }
            },
            dismissButton = { TextButton(onClick = { pendingHpi = null }) { Text("取消") } },
        )
    }

    if (showPreview) {
        StandardRecordPreviewDialog(
            vm = vm,
            record = record,
            template = template,
            catalog = state.catalog,
            onDismiss = { showPreview = false },
            onMoreExport = {
                showPreview = false
                showExport = true
            },
        )
    }

    if (showExport) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { showExport = false }, sheetState = sheetState) {
            ExportSheetContent(
                record = record,
                template = template,
                onExportPdf = { exportStandard(true) },
                onExportPng = { exportStandard(false) },
                onCopyText = {
                    FileIo.copyText(context, "病历", vm.exportCurrentText())
                    AppLog.action("copy_record_text", "record=${LogRedactor.shortId(record.id)}")
                    showExport = false
                    vm.showMessage("已复制病历全文到剪贴板")
                },
                onShareText = {
                    FileIo.shareText(context, "易病历 · ${record.patient.name.ifBlank { template.name }}", vm.exportCurrentText())
                    showExport = false
                },
                onExportRecord = {
                    AppLog.action("export_record_json_ui", "record=${LogRedactor.shortId(record.id)}")
                    pendingExport = vm.exportCurrentJson()
                    showExport = false
                    val who = record.patient.name.ifBlank { "未命名" }
                    exportLauncher.launch("易病历-${who}-${template.shortName.ifBlank { template.id }}-${RecordEngine.stampForFile()}.json")
                },
                onExportBackup = {
                    AppLog.action("export_backup_ui", "records=${state.records.size}")
                    pendingExport = vm.exportBackupJson()
                    showExport = false
                    exportLauncher.launch("easycase-backup-${RecordEngine.stampForFile()}.json")
                },
            )
        }
    }

    if (showOcr) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { if (!ocrBusy) showOcr = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            val ocrPresetName = OcrPresets.items.firstOrNull { it.id == state.ocrSettings.presetId }?.name ?: state.ocrSettings.presetId
            OcrSheetContent(
                text = ocrText,
                onTextChange = { ocrText = it },
                busy = ocrBusy,
                error = ocrError,
                engine = ocrEngine,
                onEngineChange = { ocrEngine = it },
                onlineSummary = if (state.ocrSettings.model.isBlank()) "在线 OCR 尚未配置模型" else "$ocrPresetName · ${state.ocrSettings.model}",
                onlineConfigured = state.ocrApiKey.isNotBlank() && state.ocrSettings.baseUrl.isNotBlank() && state.ocrSettings.model.isNotBlank(),
                canReRun = lastOcrUri != null && lastOcrEngine.isNotEmpty() && lastOcrEngine != ocrEngine && !ocrBusy,
                onReRun = { lastOcrUri?.let { uri -> runOcr(uri, ocrEngine) } },
                onCamera = { openCamera() },
                onGallery = { AppLog.action("ocr_gallery_open"); ocrError = ""; galleryLauncher.launch("image/*") },
                onAi = {
                    if (ocrText.isBlank()) {
                        vm.showMessage("请先拍照/选择图片识别文字，或手动输入要整理的文字")
                    } else {
                        showOcr = false
                        showAi = true
                        vm.runAi(AiPrompts.MODE_OCR, ocrText)
                    }
                },
                onAppendHpi = {
                    val clean = ocrText.trim()
                    if (clean.isEmpty()) {
                        vm.showMessage("没有可填入的识别文字")
                    } else {
                        val existing = record.values["hpi.story"]?.trim().orEmpty()
                        val block = "【拍照识别文字 · 待整理】\n$clean"
                        vm.updateValue("hpi.story", if (existing.isEmpty()) block else existing + "\n\n" + block)
                        showOcr = false
                        vm.showMessage("识别文字已填入现病史，请整理为规范病历")
                    }
                },
                onCopy = {
                    if (ocrText.isNotBlank()) {
                        FileIo.copyText(context, "识别文字", ocrText)
                        AppLog.action("ocr_text_copy", "chars=${ocrText.length}")
                        vm.showMessage("识别文字已复制")
                    }
                },
            )
        }
    }

    if (showAi) {
        AiSheet(
            vm = vm,
            state = state,
            template = template,
            record = record,
            localReport = localReport,
            onDismiss = { showAi = false },
            onJumpToField = { fieldId -> jumpToField(fieldId) },
            onOpenSettings = {
                showAi = false
                vm.navigateTab(Screen.SETTINGS)
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Patient information card
// ---------------------------------------------------------------------------

@Composable
private fun PatientCard(
    vm: AppViewModel,
    record: CaseRecord,
    catalog: Catalog,
    progress: TemplateProgress,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val p = record.patient
    val done = progress.sectionDone["patient"] ?: 0
    val total = progress.sectionTotal["patient"] ?: 3
    val genderLabel = catalog.patientFields.genders.firstOrNull { it.code == p.gender }?.label ?: "性别未填"
    val unitLabel = catalog.patientFields.ageUnits.firstOrNull { it.code == p.ageUnit }?.label ?: ""
    val ageLabel = if (p.age.isBlank()) "年龄未填" else p.age + unitLabel
    val today = remember { RecordEngine.todayYmd() }
    val accent = parseHexColor(catalog.templates.firstOrNull { it.id == record.templateId }?.accent ?: "#0F766E")

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(shape = CircleShape, color = accent.copy(alpha = 0.14f), modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Person, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("患者基本信息", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "$done/$total",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (done == total) SuccessColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "${p.name.ifBlank { "未填姓名" }} · $genderLabel · $ageLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = if (expanded) "收起" else "展开")
            }
            if (expanded) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = p.name,
                        onValueChange = { v -> vm.updatePatient { it.copy(name = v) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("姓名 *") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = p.age,
                            onValueChange = { v -> vm.updatePatient { it.copy(age = v.filter { it.isDigit() || it == '.' }.take(5)) } },
                            modifier = Modifier.weight(1f),
                            label = { Text("年龄 *") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        Column(Modifier.weight(1.5f)) {
                            Text("年龄单位", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                catalog.patientFields.ageUnits.forEach { unit ->
                                    SelectChip(unit.label, p.ageUnit == unit.code, onClick = {
                                        vm.updatePatient { it.copy(ageUnit = unit.code) }
                                    })
                                }
                            }
                        }
                    }
                    Column {
                        Text("性别 *", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            catalog.patientFields.genders.forEach { g ->
                                SelectChip(g.label, p.gender == g.code, onClick = {
                                    vm.updatePatient { it.copy(gender = g.code) }
                                })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = p.occupation,
                        onValueChange = { v -> vm.updatePatient { it.copy(occupation = v) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("职业") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    Column {
                        Text("婚姻状况", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            catalog.patientFields.maritalStatuses.forEach { status ->
                                SelectChip(status, p.maritalStatus == status, onClick = {
                                    vm.updatePatient { it.copy(maritalStatus = if (p.maritalStatus == status) "" else status) }
                                })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = p.ethnicity,
                            onValueChange = { v -> vm.updatePatient { it.copy(ethnicity = v) } },
                            modifier = Modifier.weight(0.7f),
                            label = { Text("民族") },
                            placeholder = { Text("如：汉族") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        OutlinedTextField(
                            value = p.birthPlace,
                            onValueChange = { v -> vm.updatePatient { it.copy(birthPlace = v) } },
                            modifier = Modifier.weight(1.3f),
                            label = { Text("出生地") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                    OutlinedTextField(
                        value = p.address,
                        onValueChange = { v -> vm.updatePatient { it.copy(address = v) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("现住址") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = p.admissionDate,
                            onValueChange = { v -> vm.updatePatient { it.copy(admissionDate = v) } },
                            modifier = Modifier.weight(1f),
                            label = { Text("入院日期") },
                            placeholder = { Text("YYYY-MM-DD") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        OutlinedTextField(
                            value = p.recordDate,
                            onValueChange = { v -> vm.updatePatient { it.copy(recordDate = v) } },
                            modifier = Modifier.weight(1f),
                            label = { Text("记录日期") },
                            placeholder = { Text("YYYY-MM-DD") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                    ActionChip("入院日期、记录日期填今天（$today）", onClick = {
                        vm.updatePatient { it.copy(admissionDate = today, recordDate = today) }
                    })
                    Column {
                        Text("病史陈述者", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            catalog.patientFields.sources.forEach { source ->
                                SelectChip(source, p.source == source, onClick = {
                                    vm.updatePatient { it.copy(source = source) }
                                })
                            }
                        }
                    }
                    Column {
                        Text("可靠程度", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            catalog.patientFields.reliabilities.forEach { r ->
                                SelectChip(r, p.reliability == r, onClick = {
                                    vm.updatePatient { it.copy(reliability = r) }
                                })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = p.institution,
                            onValueChange = { v -> vm.updatePatient { it.copy(institution = v) } },
                            modifier = Modifier.weight(1.4f),
                            label = { Text("实习医院 / 科室") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        OutlinedTextField(
                            value = p.ward,
                            onValueChange = { v -> vm.updatePatient { it.copy(ward = v) } },
                            modifier = Modifier.weight(1f),
                            label = { Text("病区") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = p.bedNo,
                            onValueChange = { v -> vm.updatePatient { it.copy(bedNo = v) } },
                            modifier = Modifier.weight(1f),
                            label = { Text("床号") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        OutlinedTextField(
                            value = p.recorder,
                            onValueChange = { v -> vm.updatePatient { it.copy(recorder = v) } },
                            modifier = Modifier.weight(1.4f),
                            label = { Text("记录者（学生）") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                    Text(
                        "民族、出生地、现住址、医院、床号与记录者仅用于本地导出，不会发送给 AI。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Quick actions + local critical banner
// ---------------------------------------------------------------------------

@Composable
private fun QuickActions(
    vm: AppViewModel,
    record: CaseRecord,
    localReport: AiReport,
    hasKey: Boolean,
    onExport: () -> Unit,
    onOpenAi: () -> Unit,
    onOcr: () -> Unit,
) {
    val completed = record.status == "completed"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip(
                text = if (completed) "✓ 已完成 · 点击恢复草稿" else "标记为已完成",
                onClick = { vm.setStatus(if (completed) "draft" else "completed") },
            )
            ActionChip("导出 / 复制", onClick = onExport)
            ActionChip("拍照识病历", onClick = onOcr)
            ActionChip(if (hasKey) "AI 审核" else "AI 审核（需配置）", onClick = {
                onOpenAi()
                vm.runAi(AiPrompts.MODE_REVIEW)
            })
        }
        val critical = localReport.issues.filter { it.severity == "critical" }
        if (critical.isNotEmpty()) {
            Surface(
                onClick = onOpenAi,
                shape = RoundedCornerShape(14.dp),
                color = CriticalContainer(),
                contentColor = CriticalColor(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("自动检查发现 ${critical.size} 项临床警示", style = MaterialTheme.typography.titleSmall)
                        Text(
                            critical.first().message,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Section card, guided HPI panel and field renderers
// ---------------------------------------------------------------------------

@Composable
private fun SectionCard(
    vm: AppViewModel,
    state: AppState,
    section: SectionDef,
    index: Int,
    record: CaseRecord,
    progress: TemplateProgress,
    guideOpen: Boolean,
    onToggleGuide: () -> Unit,
    onGenerateHpi: () -> Unit,
    onOpenConsult: () -> Unit,
) {
    val done = progress.sectionDone[section.id] ?: 0
    val total = progress.sectionTotal[section.id] ?: 0
    val hasAnyValue = section.fields.any { it.type != "computed" && record.values[it.id].isNullOrBlank().not() }
    val normalCount = section.fields.count {
        !it.normal.isNullOrBlank() && it.type != "computed" && RecordEngine.isApplicable(it, record.patient)
    }
    var confirmNormal by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val complete = total > 0 && done == total

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    shape = CircleShape,
                    color = if (complete) SuccessColor().copy(alpha = 0.15f) else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (complete) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = SuccessColor(), modifier = Modifier.size(16.dp))
                        } else {
                            Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(section.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                        if (total > 0) {
                            Text(
                                "$done/$total",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (complete) SuccessColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                "选填",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (section.subtitle.isNotBlank()) {
                        Text(
                            section.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (section.id == "hpi" || normalCount > 0 || hasAnyValue) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (section.id == "hpi") {
                        ActionChip(if (guideOpen) "收起引导式采集" else "引导式采集", onClick = onToggleGuide)
                        ActionChip("AI 智能问诊", onClick = onOpenConsult)
                    }
                    if (normalCount > 0) {
                        ActionChip("一键正常", onClick = {
                            if (hasAnyValue) confirmNormal = true else vm.applyNormal(section.id)
                        })
                    }
                    if (hasAnyValue) {
                        ActionChip("清空本节", onClick = { confirmClear = true })
                    }
                }
            }
            if (section.id == "hpi" && guideOpen) {
                HpiGuidePanel(vm, state.catalog, record, onGenerate = onGenerateHpi)
            }
            section.fields.forEach { field ->
                FieldBlock(vm, record, field)
            }
        }
    }

    if (confirmNormal) {
        AlertDialog(
            onDismissRequest = { confirmNormal = false },
            title = { Text("填入正常结果？") },
            text = { Text("「${section.title}」已有填写内容，将用正常结果覆盖其中 $normalCount 个可预设字段（数值类字段不受影响）。是否继续？") },
            confirmButton = {
                TextButton(onClick = {
                    vm.applyNormal(section.id)
                    confirmNormal = false
                }) { Text("填入正常") }
            },
            dismissButton = { TextButton(onClick = { confirmNormal = false }) { Text("取消") } },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空「${section.title}」？") },
            text = { Text("将清空本节所有已填写内容，且无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearSection(section.id)
                    confirmClear = false
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun HpiGuidePanel(vm: AppViewModel, catalog: Catalog, record: CaseRecord, onGenerate: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "引导式采集 · 按提示填写后一键合成",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                "只需要填写知道的片段；合成后可继续在现病史中修改。病程可直接输入数字并选择单位（数字键盘输入），引导内容仅本机保存，不会出现在病历正文中。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            catalog.hpiGuide.forEach { step ->
                if (step.key == RecordEngine.GUIDE_ONSET) {
                    val onsetNum = record.values[RecordEngine.GUIDE_ONSET_NUM].orEmpty()
                    val onsetUnit = record.values[RecordEngine.GUIDE_ONSET_UNIT].orEmpty().ifBlank { "天" }
                    val fieldColors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    )
                    Text(
                        "起病时间：病程（数字）+ 单位，自动组合为「数字+单位+前」",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = onsetNum,
                            onValueChange = { v ->
                                vm.updateValue(RecordEngine.GUIDE_ONSET_NUM, v.filter { it.isDigit() || it == '.' }.take(5))
                            },
                            modifier = Modifier.width(104.dp),
                            label = { Text("病程") },
                            placeholder = { Text("如 3") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            listOf("分钟", "小时", "天", "周", "月", "年").forEach { unit ->
                                SelectChip(unit, onsetUnit == unit, onClick = {
                                    vm.updateValue(RecordEngine.GUIDE_ONSET_UNIT, unit)
                                })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = record.values[step.key].orEmpty(),
                        onValueChange = { vm.updateValue(step.key, it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("起病诱因与具体情况") },
                        placeholder = { Text("如：受凉后出现发热；或：情绪激动时（女性注意与月经、妊娠的关系）") },
                        minLines = 1,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                    )
                    VoiceInputChip(vm, onText = { text ->
                        vm.updateValue(step.key, appendDictation(record.values[step.key].orEmpty(), text))
                    })
                } else {
                    OutlinedTextField(
                        value = record.values[step.key].orEmpty(),
                        onValueChange = { vm.updateValue(step.key, it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(step.label) },
                        placeholder = { Text(RecordEngine.displayTemplate(step.placeholder)) },
                        minLines = 1,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ),
                    )
                    VoiceInputChip(vm, onText = { text ->
                        vm.updateValue(step.key, appendDictation(record.values[step.key].orEmpty(), text))
                    })
                }
            }
            Button(onClick = onGenerate, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("合成现病史草稿")
            }
        }
    }
}

@Composable
private fun HpiConsultPanel(vm: AppViewModel, state: AppState, record: CaseRecord) {
    val log = remember(record.values[ConsultLog.KEY]) { ConsultLog.parse(record.values[ConsultLog.KEY]) }
    val step = state.consultStep
    var selectedLabel by remember(step) { mutableStateOf("") }
    var answer by remember(step, selectedLabel) { mutableStateOf("") }
    var showHistory by rememberSaveable(record.id) { mutableStateOf(false) }
    var confirmDraft by remember(step) { mutableStateOf(false) }
    var draftApplied by remember(step) { mutableStateOf(false) }
    val chief = record.values["chief.complaint"].orEmpty()
    val selected = step?.options?.firstOrNull { it.label == selectedLabel && it.inputType != "choice" }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text("AI 智能问诊", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (log.isEmpty()) "从主诉出发逐步给出问诊方向；点击「直接下一步」选项或填写内容后提交"
                        else "已记录 ${log.size} 个问诊方向",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { vm.consultRestart() },
                    enabled = !state.consultBusy && state.apiKey.isNotBlank() && chief.isNotBlank(),
                ) { Text("重新开始") }
            }

            if (chief.isBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "请先填写「主诉」，AI 才能围绕主诉给出针对性的问诊方向。",
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(onClick = { vm.consultStart() }, enabled = !state.consultBusy, shape = RoundedCornerShape(12.dp)) {
                    Text("开始智能问诊")
                }
            } else {
                if (log.isNotEmpty()) {
                    TextButton(
                        onClick = { showHistory = !showHistory },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(if (showHistory) "收起问诊记录（${log.size}）" else "查看问诊记录（${log.size}）")
                    }
                    if (showHistory) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                log.forEachIndexed { index, entry ->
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

                when {
                    state.consultBusy -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                "AI 正在思考下一个问诊方向…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                                    onClick = { vm.navigateTab(Screen.SETTINGS) },
                                    shape = RoundedCornerShape(12.dp),
                                ) { Text("去配置 AI") }
                            }
                        }
                    }
                    step == null -> {
                        Text(
                            "点击「开始智能问诊」获取第一个问诊方向。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { vm.consultStart() }, enabled = !state.consultBusy, shape = RoundedCornerShape(12.dp)) {
                            Text("开始智能问诊")
                        }
                    }
                    step.plainText.isNotEmpty() && step.options.isEmpty() && !step.finished -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                step.question,
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(onClick = { vm.consultRetry() }, shape = RoundedCornerShape(12.dp)) {
                            Text("重试（要求返回选项）")
                        }
                    }
                    step.finished -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "问诊小结",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    step.summary.ifBlank { step.question },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        if (step.draft.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "现病史草稿（AI 生成 · 需核对）",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(step.draft, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        val current = record.values["hpi.story"]?.trim().orEmpty()
                                        if (current.isNotEmpty() && !draftApplied) {
                                            confirmDraft = true
                                        } else {
                                            vm.consultApplyDraft(step.draft)
                                            draftApplied = true
                                        }
                                    },
                                    enabled = !state.consultBusy,
                                    shape = RoundedCornerShape(12.dp),
                                ) { Text(if (draftApplied) "再次写入现病史" else "写入现病史") }
                                OutlinedButton(
                                    onClick = { vm.consultRestart() },
                                    enabled = !state.consultBusy,
                                    shape = RoundedCornerShape(12.dp),
                                ) { Text("重新问诊") }
                            }
                            if (draftApplied) {
                                Text(
                                    "已写入现病史字段，请在下方现病史文本框中核对修改。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SuccessColor(),
                                )
                            }
                        } else {
                            Text(
                                "AI 认为问诊已较为全面，但未返回现病史草稿。可重新问诊或使用「引导式采集」合成。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { vm.consultRestart() },
                                enabled = !state.consultBusy,
                                shape = RoundedCornerShape(12.dp),
                            ) { Text("重新问诊") }
                        }
                    }
                    else -> {
                        if (step.stage.isNotBlank()) {
                            StatusBadge(
                                step.stage,
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(step.question, style = MaterialTheme.typography.titleSmall)
                        if (step.options.isEmpty()) {
                            Text(
                                "AI 未给出可点击选项，请重试。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(onClick = { vm.consultRetry() }, shape = RoundedCornerShape(12.dp)) { Text("重试") }
                        }
                        step.options.forEach { option ->
                            val isChoice = option.inputType == "choice"
                            val isSel = selectedLabel == option.label
                            Surface(
                                onClick = {
                                    selectedLabel = option.label
                                    answer = ""
                                    if (isChoice) {
                                        if (!state.consultBusy) vm.consultSubmit(step.question, option.label)
                                    }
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
                                        Text(
                                            option.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (isChoice) {
                                            StatusBadge(
                                                "直接下一步",
                                                MaterialTheme.colorScheme.primaryContainer,
                                                MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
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
                                        Text(
                                            option.hint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        if (selected != null) {
                            val isNum = selected.inputType == "number"
                            val isDec = selected.inputType == "decimal"
                            val numeric = isNum || isDec
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("已选择：${selected.label}", style = MaterialTheme.typography.titleSmall)
                                    if (selected.hint.isNotBlank()) {
                                        Text(
                                            selected.hint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    OutlinedTextField(
                                        value = answer,
                                        onValueChange = { v ->
                                            answer = if (numeric) {
                                                v.filter { it.isDigit() || (isDec && it == '.') }.take(8)
                                            } else {
                                                v.take(600)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = {
                                            Text(
                                                if (numeric) "填写数值" + if (selected.unit.isNotBlank()) "（${selected.unit}）" else ""
                                                else "填写具体内容"
                                            )
                                        },
                                        placeholder = {
                                            Text(
                                                selected.placeholder.ifBlank {
                                                    selected.hint.ifBlank { "请填写患者的实际情况" }
                                                }
                                            )
                                        },
                                        singleLine = numeric,
                                        minLines = if (numeric) 1 else 2,
                                        maxLines = if (numeric) 1 else 5,
                                        keyboardOptions = if (numeric) {
                                            KeyboardOptions(keyboardType = if (isNum) KeyboardType.Number else KeyboardType.Decimal)
                                        } else KeyboardOptions.Default,
                                        suffix = if (numeric && selected.unit.isNotBlank()) {
                                            {
                                                Text(
                                                    selected.unit,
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
                                            answer = if (numeric) text.filter { it.isDigit() || (isDec && it == '.') }.take(8)
                                            else appendDictation(answer, text).take(600)
                                        },
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                val raw = answer.trim()
                                                if (raw.isNotEmpty()) {
                                                    val value = if (numeric && selected.unit.isNotBlank() && !raw.endsWith(selected.unit)) {
                                                        "$raw${selected.unit}"
                                                    } else raw
                                                    vm.consultSubmit(step.question, value)
                                                }
                                            },
                                            enabled = answer.isNotBlank() && !state.consultBusy,
                                            shape = RoundedCornerShape(12.dp),
                                        ) { Text("提交并继续") }
                                        Text(
                                            "回答保存在本机病历草稿中，问诊完成后可一键写入现病史",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        } else if (step.options.isNotEmpty()) {
                            Text(
                                "带「直接下一步」标记的选项点击后直接作为回答提交；其余选项点击后填写内容再提交。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Text(
                "AI 生成的问诊方向与现病史草稿仅供参考，请结合患者实际回答核对后使用。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmDraft && step != null) {
        AlertDialog(
            onDismissRequest = { confirmDraft = false },
            title = { Text("替换现病史内容？") },
            text = { Text("现病史已有内容，AI 生成的草稿会覆盖当前文本。是否继续？") },
            confirmButton = {
                TextButton(onClick = {
                    vm.consultApplyDraft(step.draft)
                    draftApplied = true
                    confirmDraft = false
                }) { Text("替换") }
            },
            dismissButton = { TextButton(onClick = { confirmDraft = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SuggestionRow(vm: AppViewModel, field: FieldDef, currentValue: String, suggestions: List<String>) {
    if (suggestions.isEmpty()) return
    var pending by remember { mutableStateOf<String?>(null) }
    var nums by remember { mutableStateOf(listOf<String>()) }
    var current by remember { mutableStateOf("") }
    val total = remember(pending) { RecordEngine.countNumTokens(pending) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        suggestions.forEach { raw ->
            ActionChip(text = RecordEngine.displayTemplate(raw), onClick = {
                if (RecordEngine.hasNumToken(raw)) {
                    pending = raw
                    nums = emptyList()
                    current = ""
                } else {
                    vm.updateValue(field.id, RecordEngine.applySuggestion(field, currentValue, raw))
                }
            })
        }
    }
    val tpl = pending
    if (tpl != null) {
        val hint = RecordEngine.numTokenUnitHint(tpl, nums.size)
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (total > 1) "输入数字（${nums.size + 1}/$total）" else "输入数字") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "「${RecordEngine.displayTemplate(tpl)}」",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = current,
                        onValueChange = { v -> current = v.filter { it.isDigit() || it == '.' }.take(6) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (hint.isNotEmpty()) "数字（单位：$hint）" else "数字") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val v = current.trim()
                        if (v.isEmpty()) return@TextButton
                        val nextNums = nums + v
                        if (nextNums.size >= total) {
                            val filled = RecordEngine.fillNumTokens(tpl, nextNums)
                            val latest = vm.state.value.current?.values?.get(field.id) ?: currentValue
                            vm.updateValue(field.id, RecordEngine.applySuggestion(field, latest, filled))
                            pending = null
                        } else {
                            nums = nextNums
                            current = ""
                        }
                    },
                    enabled = current.trim().isNotEmpty(),
                ) { Text(if (nums.size + 1 >= total) "填入" else "下一步") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun FieldBlock(vm: AppViewModel, record: CaseRecord, field: FieldDef) {
    val value = record.values[field.id].orEmpty()
    val today = remember { RecordEngine.todayYmd() }
    val label = field.label + if (field.required && field.type != "computed") " *" else ""

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            field.type == "computed" -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(field.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("由身高、体重自动计算", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            RecordEngine.computedDisplay(field, record.values),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            field.appliesTo == "female" && record.patient.gender != "female" -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "「${field.label}」仅女性填写，当前不适用" + if (record.patient.gender.isBlank()) "（请先选择性别）" else "",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            field.type == "multi" || field.type == "select" -> {
                val isMulti = field.type == "multi"
                val selected = if (isMulti) RecordEngine.parseMulti(value) else listOf(value).filter { it.isNotBlank() }
                Text(label, style = MaterialTheme.typography.titleSmall)
                if (field.hint.isNotBlank()) {
                    Text(field.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    field.options.forEach { option ->
                        val isSelected = option in selected
                        SelectChip(option, isSelected, onClick = {
                            val next = if (isMulti) RecordEngine.toggleMulti(value, option, field.options) else if (isSelected) "" else option
                            vm.updateValue(field.id, next)
                        })
                    }
                }
                if (!isMulti && value.isNotBlank() && value !in field.options) {
                    Text(
                        "当前值：$value（不在预设选项中，可重新点选）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            field.type == "date" -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = { vm.updateValue(field.id, it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(label) },
                    placeholder = { Text(field.placeholder.ifBlank { "YYYY-MM-DD" }) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        TextButton(
                            onClick = { vm.updateValue(field.id, today) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) { Text("今天", style = MaterialTheme.typography.labelMedium) }
                    },
                    supportingText = if (field.hint.isNotBlank()) {
                        { Text(field.hint, style = MaterialTheme.typography.labelSmall) }
                    } else null,
                )
            }
            field.type == "number" || field.type == "decimal" -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = { vm.updateValue(field.id, it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(label) },
                    placeholder = if (field.placeholder.isNotBlank()) ({ Text(field.placeholder) }) else null,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    suffix = if (field.unit.isNotBlank()) {
                        { Text(field.unit, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    } else null,
                    supportingText = if (field.hint.isNotBlank()) {
                        { Text(field.hint, style = MaterialTheme.typography.labelSmall) }
                    } else null,
                )
            }
            field.type == "textarea" -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = { vm.updateValue(field.id, it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(label) },
                    placeholder = if (field.placeholder.isNotBlank()) ({ Text(RecordEngine.displayTemplate(field.placeholder)) }) else null,
                    minLines = field.rows ?: 2,
                    maxLines = 24,
                    shape = RoundedCornerShape(12.dp),
                    supportingText = if (field.hint.isNotBlank()) {
                        { Text(field.hint, style = MaterialTheme.typography.labelSmall) }
                    } else null,
                )
                VoiceInputChip(vm, onText = { text ->
                    vm.updateValue(field.id, appendDictation(record.values[field.id].orEmpty(), text))
                })
                SuggestionRow(vm, field, value, field.suggestions)
            }
            else -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = { vm.updateValue(field.id, it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(label) },
                    placeholder = if (field.placeholder.isNotBlank()) ({ Text(RecordEngine.displayTemplate(field.placeholder)) }) else null,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    supportingText = if (field.hint.isNotBlank()) {
                        { Text(field.hint, style = MaterialTheme.typography.labelSmall) }
                    } else null,
                )
                VoiceInputChip(vm, onText = { text ->
                    vm.updateValue(field.id, appendDictation(record.values[field.id].orEmpty(), text))
                })
                SuggestionRow(vm, field, value, field.suggestions)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Checklist tab
// ---------------------------------------------------------------------------

@Composable
private fun ChecklistPane(vm: AppViewModel, template: Template, record: CaseRecord, listState: LazyListState) {
    val items = template.checklist.filter { RecordEngine.isItemApplicable(it, record.patient) }
    val groups = items.groupBy { it.group }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "checklist-intro") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(
                    "问诊清单用于自查是否逐项询问（类似 Mini-CEX / OSCE 评分表）：勾选状态仅保存在本机，不进入病历正文；未确认的重点条目会在自动检查中提醒。",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        groups.forEach { (group, groupItems) ->
            item(key = "group-$group") {
                ChecklistGroupCard(vm, group, groupItems, record)
            }
        }
    }
}

@Composable
private fun ChecklistGroupCard(vm: AppViewModel, group: String, items: List<ChecklistItem>, record: CaseRecord) {
    val done = items.count { record.checklist[it.id] == true }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(group, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(
                    "$done/${items.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (done == items.size) SuccessColor() else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { if (items.isEmpty()) 0f else done.toFloat() / items.size },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (done == items.size) SuccessColor() else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            items.forEach { item ->
                val checked = record.checklist[item.id] == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.toggleChecklist(item.id) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked, onCheckedChange = { vm.toggleChecklist(item.id) })
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            textDecoration = if (checked) TextDecoration.LineThrough else null,
                        )
                        if (item.priority == "high") {
                            Spacer(Modifier.height(2.dp))
                            StatusBadge(
                                "重点",
                                MaterialTheme.colorScheme.tertiaryContainer,
                                MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Export sheet content
// ---------------------------------------------------------------------------

@Composable
private fun ExportSheetContent(
    record: CaseRecord,
    template: Template,
    onExportPdf: () -> Unit,
    onExportPng: () -> Unit,
    onCopyText: () -> Unit,
    onShareText: () -> Unit,
    onExportRecord: () -> Unit,
    onExportBackup: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("导出与分享", style = MaterialTheme.typography.titleLarge)
        Text(
            "「${record.patient.name.ifBlank { "未命名患者" }} · ${template.name}」",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onExportPdf, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text("导出标准病历 PDF（A4 多页，推荐）")
        }
        OutlinedButton(onClick = onExportPng, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text("导出标准病历图片（PNG 长图，300 DPI 高清）")
        }
        Text(
            "标准病历版式：A4 纸、宋体「入院记录」与双横线标题、基本信息两栏表；其后单栏：主诉/现病史等为「标题：内容」行内加粗格式，体格检查/专科情况/辅助检查居中，「体格检查」生命体征分栏表格，初步诊断与医师签名整体靠右；PDF 为矢量文档、图片按 300 DPI 输出，自动保存到手机「下载/EasyCase」文件夹，可直接打印或提交。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        OutlinedButton(onClick = onCopyText, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text("复制病历全文（纯文本）")
        }
        OutlinedButton(onClick = onShareText, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text("分享 / 发送病历全文")
        }
        OutlinedButton(onClick = onExportRecord, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text("导出结构化病历（.json，可导入电脑端）")
        }
        OutlinedButton(onClick = onExportBackup, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text("导出全部病历备份（.json）")
        }
        Text(
            "JSON 文件保留全部结构化字段和勾选状态，可在 Android 与 Windows 端之间互相导入；纯文本适合直接粘贴到教学作业或文档。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OcrSheetContent(
    text: String,
    onTextChange: (String) -> Unit,
    busy: Boolean,
    error: String,
    engine: String,
    onEngineChange: (String) -> Unit,
    onlineSummary: String,
    onlineConfigured: Boolean,
    canReRun: Boolean,
    onReRun: () -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onAi: () -> Unit,
    onAppendHpi: () -> Unit,
    onCopy: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("拍照识病历", style = MaterialTheme.typography.titleLarge)
        Text(
            "拍摄纸质病历、问诊笔记或检查单，或从相册选择图片。印刷体可用本机离线 OCR（不上传图片）；手写体、复杂版面建议选择在线 AI OCR。校对后交给 AI，按当前科室模板整理到主诉、现病史、既往史、查体等字段，并给出可逐项核对应用的建议。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("识别引擎", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectChip("离线 OCR（印刷体）", engine == "offline", onClick = { onEngineChange("offline") })
            SelectChip("在线 AI OCR（手写）", engine == "online", onClick = { onEngineChange("online") })
        }
        if (engine == "online") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (onlineConfigured) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (onlineConfigured) "在线服务：$onlineSummary。图片会压缩后发送给所选视觉 OCR 服务，请勿包含无关的患者身份信息。"
                    else "尚未配置在线 OCR（$onlineSummary）。请到「设置 → OCR 与语音输入」选择服务商并填写 API Key；也可以先用离线 OCR 识别印刷体。",
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCamera, enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("拍照") }
            OutlinedButton(onClick = onGallery, enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("从相册选择") }
        }
        if (canReRun) {
            OutlinedButton(onClick = onReRun, enabled = !busy, shape = RoundedCornerShape(12.dp)) {
                Text(if (engine == "online") "用在线 AI OCR 重新识别上一张图片" else "改用离线 OCR 重新识别上一张图片")
            }
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    if (engine == "online") "正在调用在线 AI 识别文字，请稍候…" else "正在识别文字，请稍候…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (error.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                Text(error, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = CriticalColor())
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("识别到的文字（可校对修改）") },
            placeholder = { Text("识别结果会显示在这里，也可以直接粘贴或手动输入文字……") },
            minLines = 6,
            maxLines = 12,
            enabled = !busy,
            shape = RoundedCornerShape(12.dp),
        )
        Button(onClick = onAi, enabled = !busy && text.isNotBlank(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Text("AI 整理并完善病历")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onAppendHpi, enabled = !busy && text.isNotBlank(), shape = RoundedCornerShape(12.dp)) { Text("填入现病史") }
            TextButton(onClick = onCopy, enabled = text.isNotBlank()) { Text("复制识别文字") }
        }
        Text(
            "「AI 整理并完善病历」需要先在「设置 → AI 助手」中配置 API Key；未配置时仍可拍照识别文字，再点「填入现病史」后手动整理。识别文字只有在你点击上述按钮后才会写入病历。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
