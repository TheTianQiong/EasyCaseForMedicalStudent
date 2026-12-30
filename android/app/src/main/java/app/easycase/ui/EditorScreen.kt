@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.easycase.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Menu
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.easycase.core.AppLog
import app.easycase.core.AppearanceOptions
import app.easycase.core.LogRedactor
import app.easycase.core.NavLabels
import app.easycase.core.AiPrompts
import app.easycase.core.ConsultLog
import app.easycase.core.DocumentSupport
import app.easycase.core.MedicalDocumentBuilder
import app.easycase.core.MedicalDocumentRenderer
import app.easycase.core.OcrHelper
import app.easycase.core.OcrPresets
import app.easycase.core.RecordEngine
import app.easycase.core.ScienceText
import app.easycase.core.appendDictation
import app.easycase.data.AiReport
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.ChecklistItem
import app.easycase.data.ExamAttachment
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
import kotlin.math.roundToInt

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
    val animationsEnabled = LocalAnimationsEnabled.current
    val progress = remember(record, template) { RecordEngine.progress(record, template) }
    val localReport = remember(record, template, state.catalog) { RecordEngine.localReport(record, template, state.catalog) }

    var uiTab by rememberSaveable(record.id) { mutableStateOf(0) }
    var showAi by rememberSaveable(record.id) { mutableStateOf(false) }
    var showExport by rememberSaveable(record.id) { mutableStateOf(false) }
    var showPreview by rememberSaveable(record.id) { mutableStateOf(false) }
    var patientExpanded by rememberSaveable(record.id) { mutableStateOf(true) }
    var guideOpen by rememberSaveable(record.id) { mutableStateOf(false) }
    var pendingHpi by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val checklistState = rememberLazyListState()
    var pendingExport by remember { mutableStateOf("") }
    // 层级折叠 / 右侧滑动条状态（按病历保存）
    val sectionCollapsed = remember(record.id) { mutableStateMapOf<String, Boolean>() }
    val fieldCollapsed = remember(record.id) { mutableStateMapOf<String, Boolean>() }
    val fieldRequesters = remember(record.id) { mutableMapOf<String, BringIntoViewRequester>() }
    var railSubSectionId by remember(record.id) { mutableStateOf<String?>(null) }
    // 悬浮图标样式：收起时为可拖动图标，点击展开完整导航；单字样式滚动时出现、点击展开完整导航、静置几秒自动隐藏。
    var railExpanded by remember(record.id) { mutableStateOf(false) }
    var railVisible by remember(record.id) { mutableStateOf(true) }
    var railInteracting by remember(record.id) { mutableStateOf(false) }
    val stripRailStyle = AppearanceOptions.normalizeNavStyle(state.navRailStyle) == AppearanceOptions.NAV_STYLE_STRIP
    var floatX by remember(record.id) { mutableStateOf(state.navFloatingX.coerceIn(0f, 1f)) }
    var floatY by remember(record.id) { mutableStateOf(state.navFloatingY.coerceIn(0f, 1f)) }
    LaunchedEffect(state.navFloatingX, state.navFloatingY) {
        floatX = state.navFloatingX.coerceIn(0f, 1f)
        floatY = state.navFloatingY.coerceIn(0f, 1f)
    }
    LaunchedEffect(state.navRailStyle) {
        if (state.navRailStyle != AppearanceOptions.NAV_STYLE_FLOATING) railExpanded = false
        railSubSectionId = null
        railVisible = true
    }
    LaunchedEffect(listState.isScrollInProgress) {
        if (stripRailStyle && listState.isScrollInProgress) railVisible = true
    }
    // 单字导航条：无滚动/无操作 3 秒后隐藏；展开完整导航后 3.5 秒无选择也隐藏，小项面板 4 秒。
    LaunchedEffect(railVisible, railExpanded, railInteracting, railSubSectionId, listState.isScrollInProgress, stripRailStyle) {
        if (!stripRailStyle || !railVisible) return@LaunchedEffect
        if (listState.isScrollInProgress || railInteracting) return@LaunchedEffect
        val waitMs = when {
            railSubSectionId != null -> 4000L
            railExpanded -> 3500L
            else -> 3000L
        }
        delay(waitMs)
        if (!listState.isScrollInProgress && !railInteracting) {
            railExpanded = false
            railSubSectionId = null
            railVisible = false
        }
    }
    LaunchedEffect(uiTab) {
        if (uiTab != 0) {
            railExpanded = false
            railSubSectionId = null
            railInteracting = false
        } else {
            railVisible = true
        }
    }
    val activeSectionId by remember(record.id, template) {
        derivedStateOf {
            when (val first = listState.firstVisibleItemIndex) {
                in Int.MIN_VALUE..0 -> "patient"
                1 -> null
                else -> template.sections.getOrNull(first - 2)?.id
            }
        }
    }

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
            val result = runCatching {
                if (engine == "online") vm.recognizeOnline(context, uri) else vm.recognizeOffline(context, uri)
            }
            ocrBusy = false
            result.onSuccess { text ->
                AppLog.info("OCR", "finish engine=$engine chars=${text.length}")
                if (text.isBlank()) ocrError = "未识别到文字，请确保照片清晰、文字尽量水平、光线充足后重试。"
                else ocrText = text
            }.onFailure {
                AppLog.error("OCR", "failed engine=$engine", it)
                val prefix = if (engine == "online") "在线文字识别失败：" else "离线文字识别失败："
                ocrError = prefix + (it.message ?: "请重试")
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = cameraFile
        if (ok && file != null && file.exists()) pendingOcrUri = Uri.fromFile(file)
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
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
        railSubSectionId = null
        val listIndex = if (sectionId == "patient") {
            patientExpanded = true
            0
        } else {
            val idx = template.sections.indexOfFirst { it.id == sectionId }
            if (idx < 0) return else {
                sectionCollapsed.remove(sectionId)
                if (fieldId.isNotBlank()) fieldCollapsed.remove(fieldId)
                idx + 2
            }
        }
        scope.launch {
            delay(120)
            listState.animateScrollToItem(listIndex)
            if (fieldId.isNotBlank() && !fieldId.startsWith("patient.")) {
                delay(220)
                val requester = fieldRequesters[fieldId]
                if (requester != null) {
                    try { requester.bringIntoView() } catch (_: Exception) { }
                }
            }
        }
    }

    fun jumpToRailSection(sectionId: String, smooth: Boolean) {
        showAi = false
        uiTab = 0
        railSubSectionId = null
        val listIndex = if (sectionId == "patient") {
            patientExpanded = true
            0
        } else {
            val idx = template.sections.indexOfFirst { it.id == sectionId }
            if (idx < 0) return
            sectionCollapsed.remove(sectionId)
            idx + 2
        }
        scope.launch {
            if (smooth) listState.animateScrollToItem(listIndex) else listState.scrollToItem(listIndex)
        }
    }

    fun jumpToRailField(sectionId: String, fieldId: String) {
        showAi = false
        uiTab = 0
        railSubSectionId = null
        val idx = template.sections.indexOfFirst { it.id == sectionId }
        if (idx < 0) return
        sectionCollapsed.remove(sectionId)
        fieldCollapsed.remove(fieldId)
        scope.launch {
            listState.scrollToItem(idx + 2)
            delay(if (animationsEnabled) 180 else 40)
            val requester = fieldRequesters[fieldId]
            if (requester != null) {
                try { requester.bringIntoView() } catch (_: Exception) { }
            }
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
            val allSectionsCollapsed = template.sections.isNotEmpty() && template.sections.all { sectionCollapsed[it.id] == true }
            val railEntries = remember(template, record.patient.gender) {
                val patientEntry = RailEntry("patient", "患者信息", "信", false)
                val sectionEntries = template.sections.map { sec ->
                    val hasAvailable = sec.fields.any {
                        it.type != "computed" && !(it.appliesTo == "female" && record.patient.gender != "female")
                    }
                    RailEntry(sec.id, sec.title, NavLabels.shortLabel(sec.id, sec.title), hasAvailable)
                }
                listOf(patientEntry) + sectionEntries
            }
            val railStyle = AppearanceOptions.normalizeNavStyle(state.navRailStyle)
            val stripStyle = railStyle == AppearanceOptions.NAV_STYLE_STRIP
            BoxWithConstraints(Modifier.fillMaxSize()) {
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
                            allCollapsed = allSectionsCollapsed,
                            onToggleCollapseAll = {
                                if (allSectionsCollapsed) {
                                    sectionCollapsed.clear()
                                    fieldCollapsed.clear()
                                } else {
                                    template.sections.forEach { sec ->
                                        sectionCollapsed[sec.id] = true
                                        sec.fields.forEach { f -> fieldCollapsed[f.id] = true }
                                    }
                                }
                            },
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
                            collapsed = sectionCollapsed[section.id] == true,
                            onToggleCollapse = {
                                sectionCollapsed[section.id] = sectionCollapsed[section.id] != true
                            },
                            fieldCollapsed = fieldCollapsed,
                            onToggleField = { fid ->
                                fieldCollapsed[fid] = fieldCollapsed[fid] != true
                            },
                            fieldRequesters = fieldRequesters,
                            onToggleGuide = { guideOpen = !guideOpen },
                            onGenerateHpi = { generateHpi() },
                        )
                        // AI 智能问诊入口：位于「主诉」与「现病史」两部分之间，一次采集现病史/专科问诊/既往史等章节。
                        if (section.id == "chief" && template.sections.any { it.id == "hpi" }) {
                            AiConsultEntryCard(onOpen = { vm.openConsult() })
                        }
                        // 实验室检查 / 影像学检查报告附件（PNG / JPG / PDF 存档与解析）。
                        if (section.id == "aux") {
                            ExamAttachmentsCard(
                                vm = vm,
                                state = state,
                                record = record,
                                onAiOrganize = { text ->
                                    showAi = true
                                    vm.runAi(AiPrompts.MODE_OCR, text)
                                },
                            )
                        }
                    }
                    item(key = "editor-footer") {
                        Text(
                            "内容修改后自动保存 · 右侧单字导航条滚动时出现、停止几秒后自动隐藏，点击可展开完整导航，选好位置或几秒无操作后自动收起；按住大项向左滑/长按可展开小项（样式可在 设置 → 外观 切换） · 标题/字段/预填项均可收起展开 · 长文本可点「窗口编辑」 · 右上角 ✨ 打开 AI 助手",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                val railMaxHeight = (maxHeight - 16.dp).coerceAtLeast(180.dp)
                if (stripStyle) {
                    // 单字导航条：滚动时出现，静置几秒后隐藏；点击展开完整导航，选择位置或几秒无操作后自动收起隐藏。
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 4.dp, top = 8.dp, bottom = 8.dp)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = railVisible && !railExpanded,
                            enter = if (animationsEnabled) fadeIn(tween(200)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220)) else EnterTransition.None,
                            exit = if (animationsEnabled) fadeOut(tween(180)) + scaleOut(targetScale = 0.92f, animationSpec = tween(180)) else ExitTransition.None,
                        ) {
                            SingleCharRail(
                                entries = railEntries,
                                activeId = activeSectionId,
                                opacity = if (railSubSectionId != null || railInteracting) 1f else state.navRailOpacity,
                                onExpand = {
                                    railVisible = true
                                    railExpanded = true
                                },
                                onOpenSub = { id ->
                                    railVisible = true
                                    railExpanded = true
                                    railSubSectionId = id
                                },
                                onInteractingChange = { railInteracting = it },
                                onScrub = { id ->
                                    railVisible = true
                                    jumpToRailSection(id, smooth = animationsEnabled)
                                },
                                modifier = Modifier.heightIn(max = railMaxHeight),
                            )
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = railVisible && railExpanded,
                            enter = if (animationsEnabled) expandHorizontally(tween(220), expandFrom = Alignment.End) + fadeIn(tween(200)) else EnterTransition.None,
                            exit = if (animationsEnabled) shrinkHorizontally(tween(180), shrinkTowards = Alignment.End) + fadeOut(tween(180)) else ExitTransition.None,
                        ) {
                            ExpandedSectionRail(
                                entries = railEntries,
                                activeId = activeSectionId,
                                onJump = { id -> jumpToRailSection(id, smooth = animationsEnabled) },
                                onSelect = {
                                    railExpanded = false
                                    railSubSectionId = null
                                    railVisible = true
                                },
                                onOpenSub = { id -> railSubSectionId = id },
                                onCollapse = {
                                    railExpanded = false
                                    railSubSectionId = null
                                    railVisible = false
                                },
                                modifier = Modifier
                                    .width(124.dp)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                } else {
                    // 悬浮图标：可拖到页面任意位置；点击后右侧展开完整导航栏。
                    val density = LocalDensity.current
                    val tabPx = with(density) { 44.dp.toPx() }
                    val maxXPx = (constraints.maxWidth - tabPx).coerceAtLeast(0f)
                    val maxYPx = (constraints.maxHeight - tabPx).coerceAtLeast(0f)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !railExpanded,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset { IntOffset((floatX * maxXPx).roundToInt(), (floatY * maxYPx).roundToInt()) },
                        enter = if (animationsEnabled) fadeIn(tween(200)) + scaleIn(initialScale = 0.85f, animationSpec = tween(220)) else EnterTransition.None,
                        exit = if (animationsEnabled) fadeOut(tween(140)) + scaleOut(targetScale = 0.85f, animationSpec = tween(160)) else ExitTransition.None,
                    ) {
                        FloatingRailIcon(
                            opacity = state.navRailOpacity,
                            onDragBy = { dx, dy ->
                                floatX = if (maxXPx > 0f) (floatX + dx / maxXPx).coerceIn(0f, 1f) else 0f
                                floatY = if (maxYPx > 0f) (floatY + dy / maxYPx).coerceIn(0f, 1f) else 0f
                            },
                            onDragEnd = { vm.setNavFloatingPosition(floatX, floatY) },
                            onClick = { railExpanded = true },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 4.dp, top = 8.dp, bottom = 8.dp)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = railExpanded,
                            enter = if (animationsEnabled) expandHorizontally(tween(240), expandFrom = Alignment.End) + fadeIn(tween(220)) else EnterTransition.None,
                            exit = if (animationsEnabled) shrinkHorizontally(tween(200), shrinkTowards = Alignment.End) + fadeOut(tween(140)) else ExitTransition.None,
                        ) {
                            ExpandedSectionRail(
                                entries = railEntries,
                                activeId = activeSectionId,
                                onJump = { id -> jumpToRailSection(id, smooth = animationsEnabled) },
                                onSelect = {
                                    railExpanded = false
                                    railSubSectionId = null
                                },
                                onOpenSub = { id -> railSubSectionId = id },
                                onCollapse = {
                                    railExpanded = false
                                    railSubSectionId = null
                                },
                                modifier = Modifier
                                    .width(124.dp)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }

                val railSubSection = template.sections.firstOrNull { it.id == railSubSectionId }
                androidx.compose.animation.AnimatedVisibility(
                    visible = railSubSection != null && railExpanded && (if (stripStyle) railVisible else true),
                    enter = if (animationsEnabled) fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 4 } else EnterTransition.None,
                    exit = if (animationsEnabled) fadeOut(tween(140)) + slideOutHorizontally(tween(160)) { it / 4 } else ExitTransition.None,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 136.dp, top = 56.dp, bottom = 56.dp),
                ) {
                    if (railSubSection != null) {
                        RailSubPanel(
                            section = railSubSection,
                            record = record,
                            onDismiss = { railSubSectionId = null },
                            onPickField = { field ->
                                jumpToRailField(railSubSection.id, field.id)
                                railSubSectionId = null
                                railExpanded = false
                            },
                            modifier = Modifier,
                        )
                    }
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
        ModalBottomSheet(onDismissRequest = { showExport = false }, sheetState = sheetState, containerColor = overlayPanelColor()) {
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
            containerColor = overlayPanelColor(),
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
                onGallery = { AppLog.action("ocr_gallery_open"); ocrError = ""; galleryLauncher.launch(arrayOf("image/png", "image/jpeg", "application/pdf")) },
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
        modifier = Modifier.fillMaxWidth().liquidGlassLens(RoundedCornerShape(20.dp)),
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
    allCollapsed: Boolean,
    onToggleCollapseAll: () -> Unit,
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
            ActionChip(if (allCollapsed) "展开全部" else "收起全部", onClick = onToggleCollapseAll)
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

/**
 * Entry card placed between 主诉 and 现病史: one AI consultation session covers HPI, specialist inquiry,
 * past/personal/reproductive/family history etc., then writes the structured drafts back to the record.
 */
@Composable
private fun AiConsultEntryCard(onOpen: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text("AI 智能问诊", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text(
                "围绕主诉一问一答，一次问诊即可采集现病史、专科问诊、既往史、个人史、婚育史/月经史、家族史等内容，问清后按章节草稿一次性写入对应病历字段。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Button(onClick = onOpen, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("开始 AI 智能问诊")
            }
        }
    }
}

@Composable
private fun SectionCard(
    vm: AppViewModel,
    state: AppState,
    section: SectionDef,
    index: Int,
    record: CaseRecord,
    progress: TemplateProgress,
    guideOpen: Boolean,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    fieldCollapsed: Map<String, Boolean>,
    onToggleField: (String) -> Unit,
    fieldRequesters: MutableMap<String, BringIntoViewRequester>,
    onToggleGuide: () -> Unit,
    onGenerateHpi: () -> Unit,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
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
        modifier = Modifier.fillMaxWidth().liquidGlassLens(RoundedCornerShape(20.dp)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale()
                    .clickable { onToggleCollapse() },
                verticalAlignment = Alignment.Top,
            ) {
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
                    if (section.subtitle.isNotBlank() && !collapsed) {
                        Text(
                            section.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                    contentDescription = if (collapsed) "展开本节" else "收起本节",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            AnimatedVisibility(
                visible = !collapsed,
                enter = if (animationsEnabled) expandVertically(tween(260)) + fadeIn(tween(220)) else EnterTransition.None,
                exit = if (animationsEnabled) shrinkVertically(tween(200)) + fadeOut(tween(140)) else ExitTransition.None,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (section.id == "hpi" || normalCount > 0 || hasAnyValue) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (section.id == "hpi") {
                                ActionChip(if (guideOpen) "收起引导式采集" else "引导式采集", onClick = onToggleGuide)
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
                        CollapsibleField(
                            vm = vm,
                            record = record,
                            field = field,
                            collapsed = fieldCollapsed[field.id] == true,
                            onToggleCollapse = { onToggleField(field.id) },
                            fieldRequesters = fieldRequesters,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = collapsed,
                enter = if (animationsEnabled) fadeIn(tween(180)) else EnterTransition.None,
                exit = if (animationsEnabled) fadeOut(tween(100)) else ExitTransition.None,
            ) {
                Text(
                    "已收起 · 点击标题展开 ${section.fields.count { it.type != "computed" }} 个字段" + if (hasAnyValue) " · 本节已有填写内容" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
private fun SuggestionRow(vm: AppViewModel, field: FieldDef, currentValue: String, suggestions: List<String>) {
    val animationsEnabled = LocalAnimationsEnabled.current
    if (suggestions.isEmpty()) return
    var pending by remember { mutableStateOf<String?>(null) }
    var nums by remember { mutableStateOf(listOf<String>()) }
    var current by remember { mutableStateOf("") }
    var open by rememberSaveable(field.id) { mutableStateOf(false) }
    val total = remember(pending) { RecordEngine.countNumTokens(pending) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(
            onClick = { open = !open },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp),
        ) {
            Icon(
                if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(3.dp))
            Text(
                "常用预填项（${suggestions.size}）" + if (open) " · 收起" else " · 展开",
                style = MaterialTheme.typography.labelSmall,
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = if (animationsEnabled) expandVertically(tween(220)) + fadeIn(tween(180)) else EnterTransition.None,
            exit = if (animationsEnabled) shrinkVertically(tween(160)) + fadeOut(tween(120)) else ExitTransition.None,
        ) {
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
private fun FieldBlock(vm: AppViewModel, record: CaseRecord, field: FieldDef, showLabel: Boolean = true) {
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
                if (showLabel) Text(label, style = MaterialTheme.typography.titleSmall)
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
                    label = if (showLabel) ({ Text(label) }) else null,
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
                    label = if (showLabel) ({ Text(label) }) else null,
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
                    label = if (showLabel) ({ Text(label) }) else null,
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
                    label = if (showLabel) ({ Text(label) }) else null,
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
// Collapsible field, popup text editor and right-side section rail
// ---------------------------------------------------------------------------

@Composable
private fun CollapsibleField(
    vm: AppViewModel,
    record: CaseRecord,
    field: FieldDef,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    fieldRequesters: MutableMap<String, BringIntoViewRequester>,
) {
    val value = record.values[field.id].orEmpty()
    val computed = field.type == "computed"
    val femaleOnly = field.appliesTo == "female" && record.patient.gender != "female"
    var showDialog by remember(field.id) { mutableStateOf(false) }
    val requester = remember(field.id) { BringIntoViewRequester() }
    SideEffect { fieldRequesters[field.id] = requester }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!computed && !femaleOnly) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onToggleCollapse, modifier = Modifier.size(28.dp).pressScale()) {
                    Icon(
                        if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                        contentDescription = if (collapsed) "展开字段" else "收起字段",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            field.label + if (field.required) " *" else "",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (collapsed) {
                        Text(
                            valuePreview(value),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (field.type == "textarea" || (field.type == "text" && value.length > 40)) {
                    TextButton(
                        onClick = { showDialog = true },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) { Text("窗口编辑", style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
        val animationsEnabled = LocalAnimationsEnabled.current
        AnimatedVisibility(
            visible = !collapsed || computed || femaleOnly,
            enter = if (animationsEnabled) expandVertically(tween(220)) + fadeIn(tween(180)) else EnterTransition.None,
            exit = if (animationsEnabled) shrinkVertically(tween(180)) + fadeOut(tween(120)) else ExitTransition.None,
        ) {
            FieldBlock(vm, record, field, showLabel = computed || femaleOnly)
        }
    }

    if (showDialog) {
        LongTextEditorDialog(
            field = field,
            initial = value,
            onDismiss = { showDialog = false },
            onSave = { text -> vm.updateValue(field.id, text) },
        )
    }
}

private fun valuePreview(value: String): String {
    val clean = value.replace('\n', ' ').trim()
    if (clean.isEmpty()) return "未填写"
    return if (clean.length > 60) clean.take(60) + "…" else clean
}

@Composable
private fun LongTextEditorDialog(
    field: FieldDef,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(TextFieldValue(initial)) }
    fun replaceSelection(transform: (String) -> String) {
        val start = value.selection.min
        val end = value.selection.max
        if (start == end) return
        val selected = value.text.substring(start, end)
        val replaced = transform(selected)
        if (replaced == selected) return
        val next = value.text.replaceRange(start, end, replaced)
        value = TextFieldValue(next, TextRange(start, start + replaced.length))
    }
    fun insertAtCursor(snippet: String) {
        val start = value.selection.min
        val end = value.selection.max
        val next = value.text.replaceRange(start, end, snippet)
        value = TextFieldValue(next, TextRange(start + snippet.length))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("窗口编辑 · ${field.label}") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (field.hint.isNotBlank()) {
                    Text(
                        field.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ActionChip("上标选中", onClick = { replaceSelection(ScienceText::toSuperscript) }, enabled = value.selection.min != value.selection.max)
                    ActionChip("下标选中", onClick = { replaceSelection(ScienceText::toSubscript) }, enabled = value.selection.min != value.selection.max)
                    ActionChip("×10⁹", onClick = { insertAtCursor("×10⁹") })
                    ActionChip("×10⁻⁹", onClick = { insertAtCursor("×10⁻⁹") })
                    ActionChip("²", onClick = { insertAtCursor("²") })
                    ActionChip("₂", onClick = { insertAtCursor("₂") })
                    ActionChip("转换 ^/_", onClick = {
                        val converted = ScienceText.normalizeScientific(value.text)
                        if (converted != value.text) value = TextFieldValue(converted, TextRange(converted.length))
                    })
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 170.dp, max = 300.dp),
                    placeholder = if (field.placeholder.isNotBlank()) {
                        { Text(RecordEngine.displayTemplate(field.placeholder)) }
                    } else null,
                    minLines = 7,
                    maxLines = 16,
                    shape = RoundedCornerShape(12.dp),
                )
                Text(
                    "支持上下标：可直接输入 10^9、10^-9、SpO_2、H_{2}O 等，保存时会自动转为 10⁹、10⁻⁹、SpO₂、H₂O；也可选中文字后点「上标选中 / 下标选中」或插入常用符号。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "${value.text.length} 字 · 保存后自动写回病历",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(ScienceText.normalizeScientific(value.text))
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private data class RailEntry(
    val id: String,
    val label: String,
    val shortLabel: String,
    val hasSub: Boolean,
)

@Composable
private fun FloatingRailIcon(
    opacity: Float,
    onDragBy: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    val animatedOpacity by animateFloatAsState(
        targetValue = opacity.coerceIn(0.15f, 1f),
        animationSpec = if (animationsEnabled) tween(300) else snap(),
        label = "floatingRailOpacity",
    )
    val glass = LocalGlassStyle.current
    val liquid = glass == AppearanceOptions.GLASS_LIQUID
    val bgAlpha = when (glass) {
        AppearanceOptions.GLASS_LIQUID -> 0f
        AppearanceOptions.GLASS_FROSTED -> 0.92f
        else -> 1f
    }
    Surface(
        modifier = modifier
            .size(44.dp)
            .graphicsLayer { alpha = animatedOpacity }
            .pressScale()
            .then(
                if (liquid) Modifier.shadow(
                    2.dp,
                    CircleShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = if (LocalAppDarkTheme.current) 0.30f else 0.14f),
                    spotColor = Color.Black.copy(alpha = if (LocalAppDarkTheme.current) 0.30f else 0.14f),
                ) else Modifier
            )
            .clip(CircleShape)
            .liquidGlassLens(CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragging = false
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!dragging && (kotlin.math.abs(dx) > 8.dp.toPx() || kotlin.math.abs(dy) > 8.dp.toPx())) {
                                dragging = true
                            }
                            if (dragging) {
                                onDragBy(change.position.x - change.previousPosition.x, change.position.y - change.previousPosition.y)
                                change.consume()
                            }
                        }
                    } finally {
                        if (dragging) onDragEnd() else onClick()
                    }
                }
            },
        shape = CircleShape,
        color = if (liquid) Color.Transparent else MaterialTheme.colorScheme.primaryContainer.copy(alpha = bgAlpha),
        contentColor = if (liquid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer,
        border = if (liquid) null else BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)),
        shadowElevation = if (liquid) 0.dp else 3.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.Menu,
                contentDescription = "展开病历导航（可拖动）",
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SingleCharRail(
    entries: List<RailEntry>,
    activeId: String?,
    opacity: Float,
    onExpand: () -> Unit,
    onOpenSub: (String) -> Unit,
    onInteractingChange: (Boolean) -> Unit,
    onScrub: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return
    var dragTargetId by remember { mutableStateOf<String?>(null) }
    val effectiveActiveId = dragTargetId ?: activeId
    val itemStepPx = with(LocalDensity.current) { 33.dp.toPx() }
    val animationsEnabled = LocalAnimationsEnabled.current
    val animatedOpacity by animateFloatAsState(
        targetValue = opacity.coerceIn(0.15f, 1f),
        animationSpec = if (animationsEnabled) tween(260) else snap(),
        label = "stripRailOpacity",
    )
    val glass = LocalGlassStyle.current
    val liquid = glass == AppearanceOptions.GLASS_LIQUID
    val bgAlpha = when (glass) {
        AppearanceOptions.GLASS_LIQUID -> 0f
        AppearanceOptions.GLASS_FROSTED -> 0.90f
        else -> 0.94f
    }
    Surface(
        modifier = modifier
            .graphicsLayer { alpha = animatedOpacity }
            .then(
                if (liquid) Modifier
                    .shadow(
                        2.dp,
                        RoundedCornerShape(16.dp),
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (LocalAppDarkTheme.current) 0.28f else 0.12f),
                        spotColor = Color.Black.copy(alpha = if (LocalAppDarkTheme.current) 0.28f else 0.12f),
                    )
                    .clip(RoundedCornerShape(16.dp))
                    .liquidGlassLens(RoundedCornerShape(16.dp))
                else Modifier
            ),
        shape = RoundedCornerShape(16.dp),
        color = if (liquid) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = bgAlpha),
        border = if (liquid) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
        shadowElevation = if (liquid) 0.dp else 4.dp,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 3.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            entries.forEachIndexed { index, entry ->
                val active = entry.id == effectiveActiveId
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .then(
                            if (liquid) Modifier
                            else Modifier.background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        )
                        .pressScale()
                        .pointerInput(entry.id, entries) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                onInteractingChange(true)
                                var subOpened = false
                                var moved = false
                                var dragTarget: String? = null
                                down.consume()
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val dx = down.position.x - change.position.x
                                        val deltaY = change.position.y - down.position.y
                                        val held = change.uptimeMillis - down.uptimeMillis
                                        if (kotlin.math.abs(deltaY) > 10.dp.toPx()) moved = true
                                        if (!subOpened && entry.hasSub && (dx > 18.dp.toPx() || (held > 450L && kotlin.math.abs(deltaY) < 22.dp.toPx()))) {
                                            subOpened = true
                                            onOpenSub(entry.id)
                                            change.consume()
                                        } else if (!subOpened && kotlin.math.abs(deltaY) > 8.dp.toPx() && dx < 14.dp.toPx()) {
                                            val steps = (deltaY / itemStepPx).roundToInt()
                                            val targetIndex = (index + steps).coerceIn(0, entries.lastIndex)
                                            val tid = entries[targetIndex].id
                                            if (tid != dragTarget) {
                                                dragTarget = tid
                                                dragTargetId = tid
                                                change.consume()
                                            }
                                        }
                                    }
                                } finally {
                                    val target = dragTarget
                                    dragTargetId = null
                                    if (!subOpened && target != null) {
                                        onScrub(target)
                                    } else if (!subOpened && !moved) {
                                        onExpand()
                                    }
                                    onInteractingChange(false)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (liquid && active) {
                        LiquidDropletHighlight(Modifier.matchParentSize(), CircleShape)
                    }
                    Text(
                        entry.shortLabel,
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) {
                            if (liquid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer
                        } else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandedSectionRail(
    entries: List<RailEntry>,
    activeId: String?,
    onJump: (String) -> Unit,
    onSelect: () -> Unit,
    onOpenSub: (String) -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return
    var dragTargetId by remember { mutableStateOf<String?>(null) }
    var rowHeightPx by remember { mutableStateOf(1f) }
    val effectiveActiveId = dragTargetId ?: activeId
    val fontSize = if (entries.size > 14) 9.5.sp else 10.5.sp
    val glass = LocalGlassStyle.current
    val liquid = glass == AppearanceOptions.GLASS_LIQUID
    val cardAlpha = when (glass) {
        AppearanceOptions.GLASS_LIQUID -> 0f
        AppearanceOptions.GLASS_FROSTED -> 0.94f
        else -> 0.97f
    }
    Surface(
        modifier = modifier
            .then(
                if (liquid) Modifier
                    .shadow(
                        2.dp,
                        RoundedCornerShape(18.dp),
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (LocalAppDarkTheme.current) 0.28f else 0.12f),
                        spotColor = Color.Black.copy(alpha = if (LocalAppDarkTheme.current) 0.28f else 0.12f),
                    )
                    .clip(RoundedCornerShape(18.dp))
                    .liquidGlassLens(RoundedCornerShape(18.dp))
                else Modifier
            ),
        shape = RoundedCornerShape(18.dp),
        color = if (liquid) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = cardAlpha),
        border = if (liquid) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
        shadowElevation = if (liquid) 0.dp else 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .pressScale()
                    .clickable { onCollapse() }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "病历导航",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "收起导航栏",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            entries.forEachIndexed { index, entry ->
                val active = entry.id == effectiveActiveId
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { if (it.height > 0) rowHeightPx = it.height.toFloat() }
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (liquid) Modifier
                            else Modifier.background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        )
                        .pressScale()
                        .pointerInput(entry.id, entries) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var subOpened = false
                                var scrubbed = false
                                var dragTarget: String? = null
                                onJump(entry.id)
                                down.consume()
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val dx = down.position.x - change.position.x
                                        val deltaY = change.position.y - down.position.y
                                        val held = change.uptimeMillis - down.uptimeMillis
                                        if (!subOpened && entry.hasSub && (dx > 18.dp.toPx() || (held > 450L && kotlin.math.abs(deltaY) < 22.dp.toPx()))) {
                                            subOpened = true
                                            onOpenSub(entry.id)
                                            change.consume()
                                        } else if (!subOpened && kotlin.math.abs(deltaY) > 8.dp.toPx()) {
                                            val steps = (deltaY / rowHeightPx).roundToInt()
                                            val targetIndex = (index + steps).coerceIn(0, entries.lastIndex)
                                            val tid = entries[targetIndex].id
                                            if (tid != dragTarget) {
                                                dragTarget = tid
                                                scrubbed = true
                                                dragTargetId = tid
                                                if (tid != entry.id) onJump(tid)
                                                change.consume()
                                            }
                                        }
                                    }
                                } finally {
                                    dragTargetId = null
                                    if (!subOpened && !scrubbed) onSelect()
                                }
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (liquid && active) {
                        LiquidDropletHighlight(Modifier.matchParentSize(), RoundedCornerShape(50))
                    }
                    Text(
                        entry.label + if (entry.hasSub) " ‹" else "",
                        fontSize = fontSize,
                        lineHeight = fontSize * 1.2f,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (active) {
                            if (liquid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer
                        } else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun RailSubPanel(
    section: SectionDef,
    record: CaseRecord,
    onDismiss: () -> Unit,
    onPickField: (FieldDef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fields = section.fields.filter {
        it.type != "computed" && !(it.appliesTo == "female" && record.patient.gender != "female")
    }
    Surface(
        modifier = modifier.width(196.dp),
        shape = RoundedCornerShape(18.dp),
        color = overlayPanelColor(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    section.title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭小项面板", modifier = Modifier.size(16.dp))
                }
            }
            Text(
                "本节小项 · ${fields.size} 项 · 点击跳转",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            if (fields.isEmpty()) {
                Text("本节没有可填写分项", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    fields.forEach { field ->
                        val v = record.values[field.id].orEmpty()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .pressScale()
                                .clickable { onPickField(field) }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    field.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (v.isNotBlank()) {
                                    Text(
                                        valuePreview(v),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (v.isNotBlank()) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "已填写",
                                    tint = SuccessColor(),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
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
        modifier = Modifier.fillMaxWidth().liquidGlassLens(RoundedCornerShape(18.dp)),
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
            val strikeAnimations = LocalAnimationsEnabled.current
            items.forEach { item ->
                val checked = record.checklist[item.id] == true
                val strikeProgress by animateFloatAsState(
                    targetValue = if (checked) 1f else 0f,
                    animationSpec = if (strikeAnimations) tween(320) else snap(),
                    label = "checklistStrike_${item.id}",
                )
                val strikeColor = MaterialTheme.colorScheme.onSurfaceVariant
                var textLayout by remember(item.id) { mutableStateOf<TextLayoutResult?>(null) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.toggleChecklist(item.id) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LiquidGlassCheckbox(checked = checked, onCheckedChange = { vm.toggleChecklist(item.id) })
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.drawWithContent {
                                drawContent()
                                val layout = textLayout ?: return@drawWithContent
                                if (strikeProgress <= 0f || layout.lineCount <= 0) return@drawWithContent
                                // Draw one strike segment per wrapped line, revealed left-to-right across the whole item.
                                val lineCounts = IntArray(layout.lineCount) { i ->
                                    (layout.getLineEnd(i, visibleEnd = true) - layout.getLineStart(i)).coerceAtLeast(1)
                                }
                                var remaining = lineCounts.sum() * strikeProgress
                                val stroke = 1.5.dp.toPx()
                                for (i in 0 until layout.lineCount) {
                                    if (remaining <= 0f) break
                                    val count = lineCounts[i]
                                    val drawn = remaining.coerceAtMost(count.toFloat())
                                    val lineStart = layout.getLineStart(i)
                                    val startX = layout.getHorizontalPosition(lineStart, usePrimaryDirection = true)
                                    val endX = if (drawn >= count) {
                                        layout.getLineRight(i)
                                    } else {
                                        val idx = drawn.toInt().coerceIn(0, count)
                                        val frac = drawn - idx
                                        val p0 = layout.getHorizontalPosition(lineStart + idx, usePrimaryDirection = true)
                                        val p1 = if (idx < count) {
                                            layout.getHorizontalPosition(lineStart + idx + 1, usePrimaryDirection = true)
                                        } else p0
                                        p0 + (p1 - p0) * frac
                                    }
                                    if (endX > startX) {
                                        val y = (layout.getLineTop(i) + layout.getLineBottom(i)) / 2f
                                        drawLine(
                                            color = strikeColor,
                                            start = Offset(startX, y),
                                            end = Offset(endX, y),
                                            strokeWidth = stroke,
                                            cap = StrokeCap.Round,
                                        )
                                    }
                                    remaining -= count
                                }
                            },
                            onTextLayout = { textLayout = it },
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
private fun ExamAttachmentsCard(
    vm: AppViewModel,
    state: AppState,
    record: CaseRecord,
    onAiOrganize: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable(record.id) { mutableStateOf("lab") }
    var engine by rememberSaveable(record.id) { mutableStateOf("offline") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var parseBusyId by remember { mutableStateOf("") }
    var parseError by remember { mutableStateOf("") }
    var dialogAtt by remember { mutableStateOf<ExamAttachment?>(null) }
    var dialogText by remember { mutableStateOf("") }

    fun parseAttachment(att: ExamAttachment) {
        if (parseBusyId.isNotEmpty()) return
        if (engine == "online" && (state.ocrApiKey.isBlank() || state.ocrSettings.baseUrl.isBlank() || state.ocrSettings.model.isBlank())) {
            parseError = "尚未配置在线 OCR，请到「设置 → OCR 与语音输入」选择供应商并填写 API Key。"
            return
        }
        scope.launch {
            parseBusyId = att.id
            parseError = ""
            runCatching { vm.recognizeAttachment(att.id, engine) }
                .onSuccess { text ->
                    if (text.isBlank()) {
                        parseError = "未识别到文字，请确保报告清晰、文字尽量水平、光线充足后重试。"
                    } else {
                        val label = if (engine == "online") state.ocrSettings.model.ifBlank { "online" } else "offline"
                        vm.updateExamAttachmentText(att.id, text, label)
                        dialogAtt = att.copy(parsedText = text, parsedEngine = label)
                        dialogText = text
                        vm.showMessage("附件解析完成，可校对后填入辅助检查")
                    }
                }
                .onFailure {
                    val prefix = if (engine == "online") "在线文字识别失败：" else "离线文字识别失败："
                    parseError = prefix + (it.message ?: "请重试")
                }
            parseBusyId = ""
        }
    }

    fun appendToAux(att: ExamAttachment, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) { vm.showMessage("没有可填入的文字"); return }
        val label = if (att.kind == "imaging") "影像学检查" else "实验室检查"
        val existing = record.values["aux.results"]?.trim().orEmpty()
        val block = "【$label · ${att.name}】\n$clean"
        val next = if (existing.isBlank() || existing == "暂缺") block else existing + "\n\n" + block
        vm.updateValue("aux.results", next)
        vm.showMessage("已填入辅助检查")
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            scope.launch {
                busy = true
                error = ""
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val name = DocumentSupport.fileName(context, uri)
                        val mimeHint = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
                        val bytes = DocumentSupport.readBytes(context, uri)
                        val detectedKind = DocumentSupport.detectKind(bytes, name, mimeHint)
                        Triple(name, DocumentSupport.mimeFor(detectedKind, bytes), bytes)
                    }
                }
                result.onSuccess { (name, mime, bytes) ->
                    vm.addExamAttachment(name, mime, kind, bytes)
                    AppLog.info("Attachment", "picked kind=$kind mime=$mime bytes=${bytes.size}")
                }.onFailure {
                    AppLog.error("Attachment", "pick failed kind=$kind", it)
                    error = it.message ?: "无法读取所选文件，请重新选择。"
                }
                busy = false
            }
        }
    }

    val onlineConfigured = state.ocrApiKey.isNotBlank() && state.ocrSettings.baseUrl.isNotBlank() && state.ocrSettings.model.isNotBlank()
    val ocrPresetName = OcrPresets.items.firstOrNull { it.id == state.ocrSettings.presetId }?.name ?: state.ocrSettings.presetId
    val onlineSummary = if (state.ocrSettings.model.isBlank()) "在线 OCR 尚未配置模型" else "$ocrPresetName · ${state.ocrSettings.model}"

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth().liquidGlassLens(RoundedCornerShape(20.dp)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AttachFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("辅助检查报告附件", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "保存实验室检查、影像学检查报告的 PNG / JPG / PDF 到本机病历存档，支持离线/在线 OCR 解析文字并填入「辅助检查结果」。附件保存在本机，不上传云端。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("实验室检查", kind == "lab", onClick = { kind = "lab" })
                SelectChip("影像学检查", kind == "imaging", onClick = { kind = "imaging" })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { error = ""; launcher.launch(arrayOf("image/png", "image/jpeg", "application/pdf")) },
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (kind == "imaging") "添加影像报告（图片 / PDF）" else "添加化验单（图片 / PDF）")
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("正在保存到存档…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (error.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                    Text(error, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = CriticalColor())
                }
            }
            Text("解析引擎", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("离线 OCR（印刷体）", engine == "offline", onClick = { engine = "offline"; parseError = "" })
                SelectChip("在线 AI OCR（手写/DeepSeek-OCR）", engine == "online", onClick = { engine = "online"; parseError = "" })
            }
            if (engine == "online") {
                Text(
                    if (onlineConfigured) "当前在线服务：$onlineSummary（图片/PDF 每页约为 JPEG 后发送，PDF 最多前 10 页）。"
                    else "尚未配置在线 OCR（$onlineSummary）。请到「设置 → OCR 与语音输入」选择供应商并填写 API Key；可先使用离线 OCR。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (parseError.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = CriticalContainer(), modifier = Modifier.fillMaxWidth()) {
                    Text(parseError, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = CriticalColor())
                }
            }
            if (record.attachments.isEmpty()) {
                Text(
                    "暂无报告附件。添加的化验单/影像报告会随病历保存在本机存档中，可随时解析并填入辅助检查。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            record.attachments.sortedByDescending { it.createdAt }.forEach { att ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (att.kind == "imaging") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    if (att.kind == "imaging") "影像" else "化验",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (att.kind == "imaging") MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Icon(
                                if (att.mime == "application/pdf") Icons.Rounded.Description else Icons.Rounded.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(att.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${formatAttachmentSize(att.size)} · ${if (att.mime == "application/pdf") "PDF" else "图片"} · ${att.createdAt.take(10)}" +
                                        if (att.parsedText.isNotBlank()) " · 已解析" else " · 未解析",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { vm.removeExamAttachment(att.id) }, enabled = parseBusyId.isEmpty()) {
                                Icon(Icons.Rounded.Delete, contentDescription = "删除附件", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                            }
                        }
                        if (att.parsedText.isNotBlank()) {
                            Text(
                                att.parsedText.replace(Regex("\\s+"), " ").take(110) + if (att.parsedText.length > 110) "…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { parseAttachment(att) },
                                enabled = parseBusyId.isEmpty() && !busy,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                if (parseBusyId == att.id) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (engine == "online") "在线解析中…" else "离线解析中…")
                                } else {
                                    Text(if (att.parsedText.isBlank()) "解析文字" else "重新解析")
                                }
                            }
                            if (att.parsedText.isNotBlank()) {
                                TextButton(onClick = { dialogAtt = att; dialogText = att.parsedText }, enabled = parseBusyId.isEmpty()) {
                                    Text("查看 / 填入辅助检查")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val editing = dialogAtt
    if (editing != null) {
        AlertDialog(
            onDismissRequest = { dialogAtt = null },
            title = { Text("${if (editing.kind == "imaging") "影像学检查" else "实验室检查"} · ${editing.name}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "解析文字（可校对修改）。「填入辅助检查」会追加到「辅助检查结果」字段；「AI 整理病历」会将文字交给 AI 助手按当前模板整理。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = dialogText,
                        onValueChange = { dialogText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        minLines = 6,
                        maxLines = 12,
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        vm.updateExamAttachmentText(editing.id, dialogText, editing.parsedEngine)
                        dialogAtt = null
                        onAiOrganize(dialogText)
                    }, enabled = dialogText.isNotBlank()) { Text("AI 整理病历") }
                    Button(onClick = {
                        vm.updateExamAttachmentText(editing.id, dialogText, editing.parsedEngine)
                        appendToAux(editing, dialogText)
                        dialogAtt = null
                    }, enabled = dialogText.isNotBlank(), shape = RoundedCornerShape(10.dp)) { Text("填入辅助检查") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.updateExamAttachmentText(editing.id, dialogText, editing.parsedEngine)
                    dialogAtt = null
                }) { Text("保存并关闭") }
            },
        )
    }
}

private fun formatAttachmentSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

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
            "拍摄纸质病历、问诊笔记、化验单或影像报告，或选择 PNG / JPG 图片与 PDF 文件（PDF 最多解析前 10 页）。印刷体可用本机离线 OCR（不上传图片）；手写体、复杂版面建议选择在线 AI OCR（DeepSeek-OCR 请到「设置 → OCR 与语音输入」按官方 vLLM/兼容服务配置）。校对后交给 AI，按当前科室模板整理到主诉、现病史、既往史、查体等字段，并给出可逐项核对应用的建议。",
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
            OutlinedButton(onClick = onGallery, enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("选择图片 / PDF") }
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
