package app.easycase.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.easycase.core.AiClient
import app.easycase.core.AppLog
import app.easycase.core.LogRedactor
import app.easycase.core.AiException
import app.easycase.core.AiParser
import app.easycase.core.AiPrompts
import app.easycase.core.AiUsage
import app.easycase.core.AiUsageDoc
import app.easycase.core.AppearanceOptions
import app.easycase.core.OledSupport
import app.easycase.core.AppVersion
import app.easycase.core.ConsultLog
import app.easycase.core.ConsultRules
import app.easycase.core.ConsultTargets
import app.easycase.core.CustomModules
import app.easycase.core.LocalStore
import app.easycase.core.OnlineDiff
import app.easycase.core.OnlineOcrClient
import app.easycase.core.QrSync
import app.easycase.core.RecordEngine
import app.easycase.core.RemoteSyncClient
import app.easycase.core.SyncService
import app.easycase.core.UpdateCheckDto
import app.easycase.core.UpdateClient
import app.easycase.core.VoiceClient
import app.easycase.data.AiReport
import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.ChatTurn
import app.easycase.data.ConsultEntry
import app.easycase.data.ConsultStep
import app.easycase.data.DeletedRecord
import app.easycase.data.PatientInfo
import app.easycase.data.SectionDef
import app.easycase.data.SyncConfig
import app.easycase.data.SyncSecrets
import app.easycase.data.SyncableSettings
import app.easycase.data.Template
import app.easycase.data.TermsDoc
import app.easycase.data.ToolSettings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { HOME, TEMPLATES, SETTINGS, EDITOR, CONSULT }

data class AppState(
    val loading: Boolean = true,
    val fatalError: String = "",
    val screen: Screen = Screen.HOME,
    val catalog: Catalog = Catalog(),
    val records: List<CaseRecord> = emptyList(),
    val current: CaseRecord? = null,
    val aiSettings: AiSettings = AiSettings(),
    val apiKey: String = "",
    val aiBusy: String = "",
    val aiError: String = "",
    val aiReport: AiReport? = null,
    val aiStale: Boolean = false,
    val aiChat: List<ChatTurn> = emptyList(),
    val aiUsage: AiUsageDoc = AiUsageDoc(),
    // Appearance
    val themeMode: String = "system", // system | light | dark
    val themeColor: String = "teal",  // preset id or "system"
    val navRailOpacity: Float = 0.55f, // 未选中/未展开的病历导航栏透明度
    val navRailStyle: String = AppearanceOptions.NAV_STYLE_STRIP, // strip 单字导航条 | floating 悬浮图标
    val navFloatingX: Float = 1f,      // 悬浮图标归一化位置 0..1
    val navFloatingY: Float = 0.5f,
    val pureBlackMode: String = AppearanceOptions.PURE_BLACK_AUTO, // auto | on | off
    val oledDetected: Boolean = false,
    val glassStyle: String = AppearanceOptions.GLASS_CLASSIC, // classic | frosted | liquid
    // Terms of use
    val termsDoc: TermsDoc = TermsDoc(),
    val termsAccepted: Boolean = false,
    // Sync (WebDAV / S3)
    val syncConfig: SyncConfig = SyncConfig(),
    val webdavPasswordSaved: Boolean = false,
    val s3SecretSaved: Boolean = false,
    val syncBusy: Boolean = false,
    val syncMessage: String = "",
    val syncError: String = "",
    val lastSyncAt: String = "",
    // Online record management (同步与备份 → 在线病历管理)
    val onlineBusy: Boolean = false,
    val onlineLoaded: Boolean = false,
    val onlineDiff: OnlineDiff = OnlineDiff(),
    val onlineMessage: String = "",
    val onlineError: String = "",
    // AI guided HPI consultation
    val consultStep: ConsultStep? = null,
    val consultBusy: Boolean = false,
    val consultError: String = "",
    val consultDrafts: Map<String, String> = emptyMap(),
    // Online OCR (handwriting) & voice input
    val ocrSettings: ToolSettings = ToolSettings(),
    val ocrApiKey: String = "",
    val voiceSettings: ToolSettings = ToolSettings(),
    val voiceApiKey: String = "",
    // Update / release channel
    val updateChannel: String = "stable",
    val autoCheckUpdate: Boolean = true,
    val updateChecking: Boolean = false,
    val updateInfo: UpdateCheckDto? = null,
    val showUpdateDialog: Boolean = false,
    val updateBusy: Boolean = false,
    val updateStatus: String = "",
    val updatePercent: Int = -1,
    val updateError: String = "",
    val snackbar: String = "",
    val snackbarSeq: Long = 0,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = LocalStore(app)
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()
    private var saveJob: Job? = null
    private var consultDraftJob: Job? = null
    private var baseCatalog: Catalog = Catalog()
    private var customModules: Map<String, List<SectionDef>> = emptyMap()
    private var deletedRecords: List<DeletedRecord> = emptyList()

    init {
        try {
            val catalogText = app.assets.open("catalog.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            baseCatalog = AppJson.decodeFromString(Catalog.serializer(), catalogText)
            customModules = store.loadCustomModules()
            deletedRecords = store.loadDeletedRecords()
            val catalog = CustomModules.merge(baseCatalog, customModules)
            val termsText = runCatching {
                app.assets.open("terms.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrDefault("")
            val termsDoc = if (termsText.isBlank()) TermsDoc() else runCatching {
                AppJson.decodeFromString(TermsDoc.serializer(), termsText)
            }.getOrDefault(TermsDoc())
            val records = store.loadCases().sortedByDescending { it.updatedAt }
            val syncConfig = store.loadSyncConfig()
            val syncSecrets = store.loadSyncSecrets()
            val aiDeviceName = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" ").ifEmpty { "Android 设备" }.take(40)
            val loadedAiUsage = store.loadAiUsage()
            val aiUsageDoc = AiUsage.ensureDevice(
                loadedAiUsage,
                store.loadOrCreateAiDeviceId(),
                aiDeviceName,
                "android",
                RecordEngine.nowIso(),
            )
            runCatching { store.saveAiUsage(aiUsageDoc) }
            val acceptedVersion = store.loadAcceptedTermsVersion()
            _state.value = AppState(
                loading = false,
                catalog = catalog,
                records = records,
                aiSettings = store.loadSettings(),
                apiKey = store.loadApiKey(),
                ocrSettings = store.loadOcrSettings(),
                ocrApiKey = store.loadOcrApiKey(),
                voiceSettings = store.loadVoiceSettings(),
                voiceApiKey = store.loadVoiceApiKey(),
                themeMode = store.loadThemeMode(),
                themeColor = store.loadThemeColor(),
                navRailOpacity = store.loadNavRailOpacity(),
                navRailStyle = store.loadNavRailStyle(),
                navFloatingX = store.loadNavFloatX(),
                navFloatingY = store.loadNavFloatY(),
                pureBlackMode = store.loadPureBlackMode(),
                oledDetected = runCatching { OledSupport.detectOled() }.getOrDefault(false),
                glassStyle = store.loadGlassStyle(),
                termsDoc = termsDoc,
                termsAccepted = termsDoc.version.isNotBlank() && acceptedVersion == termsDoc.version,
                syncConfig = syncConfig,
                webdavPasswordSaved = syncSecrets.webdavPassword.isNotBlank(),
                s3SecretSaved = syncSecrets.s3SecretKey.isNotBlank(),
                lastSyncAt = store.loadLastSyncAt(),
                updateChannel = store.loadUpdateChannel(),
                autoCheckUpdate = store.loadAutoCheck(),
                aiUsage = aiUsageDoc,
            )
            val st = _state.value
            AppLog.info(
                "App",
                "init catalogTemplates=${catalog.templates.size} records=${records.size} themeMode=${st.themeMode} themeColor=${st.themeColor} " +
                    "aiModel=${st.aiSettings.model} aiKeyConfigured=${st.apiKey.isNotBlank()} ocrPreset=${st.ocrSettings.presetId} ocrKeyConfigured=${st.ocrApiKey.isNotBlank()} " +
                    "voicePreset=${st.voiceSettings.presetId} voiceKeyConfigured=${st.voiceApiKey.isNotBlank()} termsVersion=${st.termsDoc.version} termsAccepted=${st.termsAccepted} " +
                    "syncProvider=${st.syncConfig.provider} syncRecords=${st.syncConfig.syncRecords} syncSettings=${st.syncConfig.syncSettings} syncAiUsage=${st.syncConfig.syncAiUsage} syncAuto=${st.syncConfig.autoSync} " +
                    "updateChannel=${st.updateChannel} autoCheckUpdate=${st.autoCheckUpdate} lastSyncAt=${st.lastSyncAt}",
            )
            AppLog.action("app_start", "records=${records.size} termsAccepted=${st.termsAccepted}")
            if (_state.value.autoCheckUpdate) {
                viewModelScope.launch {
                    delay(1500)
                    checkForUpdate(manual = false)
                }
            }
            if (syncConfig.autoSync && syncConfig.provider != "none" && (syncConfig.syncRecords || syncConfig.syncSettings || syncConfig.syncAiUsage)) {
                viewModelScope.launch {
                    delay(2500)
                    syncNow(manual = false)
                }
            }
        } catch (e: Exception) {
            AppLog.error("App", "init failed", e)
            _state.value = AppState(loading = false, fatalError = "初始化失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun templateFor(templateId: String): Template? = _state.value.catalog.templates.firstOrNull { it.id == templateId }

    // ------------------------------------------------------------ custom modules

    private fun rawSections(templateId: String): List<SectionDef> = customModules[templateId].orEmpty()

    fun customModulesFor(templateId: String): List<SectionDef> =
        rawSections(templateId).filter { it.id.startsWith(CustomModules.PREFIX) }

    /** Local override of one built-in template section (null = use built-in default). */
    fun sectionTemplateFor(templateId: String, sectionId: String): SectionDef? {
        val oid = CustomModules.overrideId(sectionId)
        val original = baseCatalog.templates.firstOrNull { it.id == templateId }?.sections?.firstOrNull { it.id == sectionId }
        return rawSections(templateId).firstOrNull { it.id == oid }
            ?.let { CustomModules.normalizeOverride(sectionId, it, original) }
    }

    fun saveSectionTemplate(templateId: String, sectionId: String, section: SectionDef): Boolean {
        if (sectionId.isBlank()) return false
        val original = baseCatalog.templates.firstOrNull { it.id == templateId }?.sections?.firstOrNull { it.id == sectionId }
        val norm = CustomModules.normalizeOverride(sectionId, section, original) ?: return false
        val oid = CustomModules.overrideId(sectionId)
        val raw = rawSections(templateId).filter { it.id != oid } + norm
        customModules = customModules + (templateId to raw)
        store.saveCustomModules(customModules)
        rebuildCatalog()
        AppLog.action("section_template_save", "template=$templateId section=$sectionId fields=${norm.fields.size}")
        showMessage("已保存「${norm.title}」章节模板（仅本机生效）")
        return true
    }

    fun resetSectionTemplate(templateId: String, sectionId: String) {
        val oid = CustomModules.overrideId(sectionId)
        val raw = rawSections(templateId).filter { it.id != oid }
        customModules = if (raw.isEmpty()) customModules - templateId else customModules + (templateId to raw)
        store.saveCustomModules(customModules)
        rebuildCatalog()
        AppLog.action("section_template_reset", "template=$templateId section=$sectionId")
        showMessage("已恢复默认章节模板")
    }

    /** Backward-compatible PE helpers. */
    fun peTemplateFor(templateId: String): SectionDef? = sectionTemplateFor(templateId, CustomModules.PE_SECTION_ID)

    fun savePeTemplate(templateId: String, section: SectionDef): Boolean =
        saveSectionTemplate(templateId, CustomModules.PE_SECTION_ID, section)

    fun resetPeTemplate(templateId: String) = resetSectionTemplate(templateId, CustomModules.PE_SECTION_ID)

    fun saveCustomModule(templateId: String, section: SectionDef) {
        val fallback = "m" + System.currentTimeMillis().toString(36)
        val existingIds = customModulesFor(templateId).map { it.id }.toSet()
        val draft = if (section.id.startsWith(CustomModules.PREFIX)) section else section.copy(
            id = CustomModules.PREFIX + nextModuleKey(existingIds),
        )
        val norm = CustomModules.normalize(draft, fallback) ?: return
        val overrides = rawSections(templateId).filter { it.id.startsWith(CustomModules.OVERRIDE_PREFIX) }
        val list = overrides + (customModulesFor(templateId).filter { it.id != norm.id } + norm)
        customModules = customModules + (templateId to list)
        store.saveCustomModules(customModules)
        rebuildCatalog()
        AppLog.action("custom_module_save", "template=${templateId} section=${norm.id} fields=${norm.fields.size}")
        showMessage("已保存自定义模块「${norm.title}」")
    }

    fun deleteCustomModule(templateId: String, sectionId: String) {
        val overrides = rawSections(templateId).filter { it.id.startsWith(CustomModules.OVERRIDE_PREFIX) }
        val list = overrides + customModulesFor(templateId).filter { it.id != sectionId }
        customModules = if (list.isEmpty()) customModules - templateId else customModules + (templateId to list)
        store.saveCustomModules(customModules)
        rebuildCatalog()
        AppLog.action("custom_module_delete", "template=$templateId section=$sectionId")
        showMessage("已删除自定义模块")
    }

    fun nextModuleKey(existing: Set<String>): String {
        var n = existing.size + 1
        while (true) {
            val key = "m${System.currentTimeMillis().toString(36)}$n"
            if (CustomModules.PREFIX + key !in existing) return key
            n++
        }
    }

    private fun rebuildCatalog() {
        val merged = CustomModules.merge(baseCatalog, customModules)
        _state.update { it.copy(catalog = merged) }
    }

    // ---------------------------------------------------------------- navigation

    fun navigateTab(screen: Screen) {
        if (screen == Screen.EDITOR || screen == Screen.CONSULT) return
        AppLog.action("navigate", "from=${_state.value.screen} to=$screen")
        saveJob?.cancel()
        if (_state.value.screen == Screen.EDITOR || _state.value.screen == Screen.CONSULT) {
            if (_state.value.screen == Screen.CONSULT) {
                consultDraftJob?.cancel()
                persistConsultDrafts(_state.value.consultDrafts)
            }
            flushSave()
            _state.update {
                it.copy(
                    screen = screen, current = null, aiReport = null, aiStale = false,
                    aiChat = emptyList(), aiError = "", aiBusy = "",
                    consultStep = null, consultBusy = false, consultError = "", consultDrafts = emptyMap(),
                    records = it.records.sortedByDescending { r -> r.updatedAt },
                )
            }
        } else {
            _state.update { it.copy(screen = screen) }
        }
    }

    fun goBack() {
        AppLog.action("back", "from=${_state.value.screen}")
        when (_state.value.screen) {
            Screen.CONSULT -> closeConsult()
            Screen.EDITOR -> navigateTab(Screen.HOME)
            Screen.TEMPLATES, Screen.SETTINGS -> _state.update { it.copy(screen = Screen.HOME) }
            Screen.HOME -> Unit
        }
    }

    fun openConsult() {
        val s = _state.value
        if (s.screen != Screen.EDITOR) return
        val record = s.current ?: return
        AppLog.action("consult_open", "record=${LogRedactor.shortId(record.id)} template=${record.templateId}")
        _state.update {
            it.copy(
                screen = Screen.CONSULT,
                consultDrafts = ConsultLog.loadDrafts(record.values[ConsultLog.DRAFTS_KEY], record.values[ConsultLog.DRAFT_KEY]),
                consultError = "",
            )
        }
        if (_state.value.consultStep == null && !_state.value.consultBusy) consultStart()
    }

    fun closeConsult() {
        if (_state.value.screen != Screen.CONSULT) return
        AppLog.action("consult_close", "draftFields=${_state.value.consultDrafts.count { it.value.isNotBlank() }} draftLen=${_state.value.consultDrafts.values.sumOf { it.length }}")
        consultDraftJob?.cancel()
        persistConsultDrafts(_state.value.consultDrafts)
        flushSave()
        _state.update { it.copy(screen = Screen.EDITOR, consultError = "") }
    }

    fun createRecord(templateId: String) {
        val tpl = templateFor(templateId) ?: return
        flushSave()
        val now = RecordEngine.nowIso()
        val today = RecordEngine.todayYmd()
        val record = CaseRecord(
            id = RecordEngine.newId(),
            templateId = tpl.id,
            templateName = tpl.name,
            patient = PatientInfo(
                gender = tpl.defaultGender.orEmpty(),
                ageUnit = if (tpl.id == "pediatrics") "month" else "year",
                admissionDate = today,
                recordDate = today,
                source = "患者本人",
                reliability = "可靠",
            ),
            status = "draft",
            createdAt = now,
            updatedAt = now,
        )
        _state.update {
            it.copy(
                screen = Screen.EDITOR,
                records = listOf(record) + it.records,
                current = record,
                aiReport = null, aiStale = false, aiChat = emptyList(), aiError = "", aiBusy = "",
                consultStep = null, consultBusy = false, consultError = "", consultDrafts = emptyMap(),
            )
        }
        persistNow(_state.value.records)
        AppLog.action("record_create", "record=${LogRedactor.shortId(record.id)} template=${tpl.id}")
    }

    fun openRecord(id: String) {
        val record = _state.value.records.firstOrNull { it.id == id } ?: return
        flushSave()
        _state.update {
            it.copy(
                screen = Screen.EDITOR, current = record, aiReport = null, aiStale = false,
                aiChat = emptyList(), aiError = "", aiBusy = "",
                consultStep = null, consultBusy = false, consultError = "", consultDrafts = emptyMap(),
            )
        }
        AppLog.action("record_open", "record=${LogRedactor.shortId(record.id)} template=${record.templateId}")
    }

    fun deleteRecord(id: String) {
        val record = _state.value.records.firstOrNull { it.id == id } ?: return
        val remaining = _state.value.records.filter { it.id != id }
        if (_state.value.current?.id == id) {
            saveJob?.cancel()
            _state.update {
                it.copy(
                    screen = Screen.HOME, records = remaining, current = null,
                    aiReport = null, aiChat = emptyList(), aiError = "", aiBusy = "", aiStale = false,
                )
            }
            persistNow(remaining)
        } else {
            _state.update { it.copy(records = remaining) }
            persistNow(remaining)
        }
        // Record a local tombstone; it is pushed as cloud deleted.json so the next sync will not pull this record back.
        deletedRecords = deletedRecords.filter { it.id != id } + DeletedRecord(id = id, deletedAt = RecordEngine.nowIso())
        runCatching { store.saveDeletedRecords(deletedRecords) }
        AppLog.action("record_delete", "record=${LogRedactor.shortId(record.id)} template=${record.templateId} tombstone=true")
        showMessage("已删除「${record.patient.name.ifBlank { record.templateName }}」的病历")
    }

    // ------------------------------------------------------------------ editing

    private fun mutateCurrent(transform: (CaseRecord) -> CaseRecord) {
        val current = _state.value.current ?: return
        val updated = transform(current).copy(updatedAt = RecordEngine.nowIso())
        _state.update { s ->
            s.copy(
                current = updated,
                records = s.records.map { if (it.id == updated.id) updated else it },
                aiStale = if (s.aiReport != null) true else s.aiStale,
            )
        }
        scheduleSave()
    }

    fun updateValue(fieldId: String, value: String) {
        mutateCurrent { it.copy(values = it.values + (fieldId to value)) }
    }

    fun updatePatient(transform: (PatientInfo) -> PatientInfo) {
        mutateCurrent { it.copy(patient = transform(it.patient)) }
    }

    fun toggleChecklist(itemId: String) {
        mutateCurrent { rec ->
            val checked = rec.checklist[itemId] == true
            val next = rec.checklist.toMutableMap()
            if (checked) next.remove(itemId) else next[itemId] = true
            rec.copy(checklist = next)
        }
    }

    fun applyNormal(sectionId: String) {
        val rec = _state.value.current ?: return
        val tpl = templateFor(rec.templateId) ?: return
        val section = tpl.sections.firstOrNull { it.id == sectionId } ?: return
        val values = rec.values.toMutableMap()
        var count = 0
        for (field in section.fields) {
            val normal = field.normal
            if (!normal.isNullOrBlank() && field.type != "computed" && RecordEngine.isApplicable(field, rec.patient)) {
                values[field.id] = normal
                count++
            }
        }
        if (count == 0) return
        mutateCurrent { it.copy(values = values) }
        AppLog.action("section_apply_normal", "record=${LogRedactor.shortId(rec.id)} section=$sectionId count=$count")
        showMessage("已填入 $count 项正常结果，请结合查体实际修改异常项")
    }

    fun clearSection(sectionId: String) {
        val rec = _state.value.current ?: return
        val tpl = templateFor(rec.templateId) ?: return
        val section = tpl.sections.firstOrNull { it.id == sectionId } ?: return
        val ids = section.fields.map { it.id }.toSet()
        mutateCurrent { it.copy(values = it.values.filterKeys { key -> key !in ids }) }
        AppLog.action("section_clear", "record=${LogRedactor.shortId(rec.id)} section=$sectionId cleared=${ids.size}")
        showMessage("已清空「${section.title}」")
    }

    /** Generates a draft for 现病史 from the guided inputs; returns true if text was written. */
    fun generateHpi(): String {
        val rec = _state.value.current ?: return ""
        val text = RecordEngine.composeHpi(rec.values)
        if (text.isNotBlank()) {
            mutateCurrent { it.copy(values = it.values + ("hpi.story" to text)) }
            AppLog.action("hpi_generate", "record=${LogRedactor.shortId(rec.id)} length=${text.length}")
        }
        return text
    }

    fun setStatus(status: String) {
        mutateCurrent { it.copy(status = status) }
        AppLog.action("record_status", "record=${LogRedactor.shortId(_state.value.current?.id)} status=$status")
        showMessage(if (status == "completed") "已标记为已完成" else "已恢复为草稿")
    }

    // ---------------------------------------------------------------- saving

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(350)
            val snapshot = _state.value.records
            withContext(Dispatchers.IO) {
                runCatching {
                    store.saveCases(snapshot)
                    AppLog.debug("Store", "cases saved count=${snapshot.size}")
                }.onFailure { AppLog.error("Store", "save cases failed count=${snapshot.size}", it) }
            }
        }
    }

    private fun persistNow(records: List<CaseRecord>) {
        runCatching { store.saveCases(records) }
            .onSuccess { AppLog.debug("Store", "cases persisted count=${records.size}") }
            .onFailure { AppLog.error("Store", "persist cases failed count=${records.size}", it) }
    }

    fun flushSave() {
        saveJob?.cancel()
        saveJob = null
        runCatching { store.saveCases(_state.value.records) }
    }

    override fun onCleared() {
        AppLog.info("Lifecycle", "AppViewModel cleared")
        flushSave()
        super.onCleared()
    }

    // ---------------------------------------------------------------------- AI

    private fun recordAiUsage(
        mode: String,
        templateName: String = "",
        inputChars: Int = 0,
        outputChars: Int = 0,
        success: Boolean = true,
        durationMs: Long = 0L,
        suggestions: Int = 0,
    ) {
        val doc = AiUsage.record(
            _state.value.aiUsage, mode, templateName, inputChars, outputChars, success, durationMs, suggestions,
        )
        _state.update { it.copy(aiUsage = doc) }
        runCatching { store.saveAiUsage(doc) }
    }

    private fun recordAiApplied(count: Int) {
        val doc = AiUsage.recordApplied(_state.value.aiUsage, count)
        if (doc != _state.value.aiUsage) {
            _state.update { it.copy(aiUsage = doc) }
            runCatching { store.saveAiUsage(doc) }
        }
    }

    fun runAi(mode: String, extraText: String = "") {
        val s = _state.value
        val record = s.current ?: return
        val template = templateFor(record.templateId) ?: return
        if (s.aiBusy.isNotEmpty()) return
        if (s.apiKey.isBlank()) {
            _state.update { it.copy(aiError = "尚未配置 AI 服务 API Key。请到「设置 → AI 助手」选择服务商并填写 API Key；未配置时仍可使用「自动检查」。") }
            return
        }
        val messages = when (mode) {
            AiPrompts.MODE_REVIEW -> AiPrompts.reviewMessages(template, record, s.catalog)
            AiPrompts.MODE_COMPLETE -> AiPrompts.completeMessages(template, record, s.catalog)
            AiPrompts.MODE_POLISH -> AiPrompts.polishMessages(template, record, s.catalog)
            AiPrompts.MODE_OCR -> AiPrompts.ocrMessages(template, record, s.catalog, extraText)
            else -> return
        }
        val settings = s.aiSettings
        val key = s.apiKey
        val inputChars = messages.sumOf { it.content.length }
        AppLog.action("ai_run", "mode=$mode model=${settings.model} record=${LogRedactor.shortId(record.id)} extraLen=${extraText.length} messages=${messages.size}")
        _state.update { it.copy(aiBusy = mode, aiError = "") }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            try {
                val content = withContext(Dispatchers.IO) { AiClient.chat(settings, key, messages) }
                val report = withContext(Dispatchers.Default) { AiParser.parse(content, mode, template) }
                AppLog.info("AI", "run success mode=$mode chars=${content.length} patches=${report.patches.size} costMs=${System.currentTimeMillis() - started}")
                recordAiUsage(mode, template.name, inputChars, content.length, true, System.currentTimeMillis() - started, report.patches.size)
                if (_state.value.current?.id == record.id) {
                    _state.update { it.copy(aiBusy = "", aiError = "", aiReport = report, aiStale = false) }
                } else {
                    _state.update { it.copy(aiBusy = "") }
                }
            } catch (e: Exception) {
                AppLog.error("AI", "run failed mode=$mode costMs=${System.currentTimeMillis() - started}", e)
                recordAiUsage(mode, template.name, inputChars, 0, false, System.currentTimeMillis() - started)
                if (_state.value.current?.id == record.id) {
                    _state.update { it.copy(aiBusy = "", aiError = e.message ?: "AI 请求失败，请稍后重试。") }
                } else {
                    _state.update { it.copy(aiBusy = "") }
                }
            }
        }
    }

    fun sendChat(text: String) {
        val question = text.trim()
        if (question.isEmpty()) return
        val s = _state.value
        val record = s.current ?: return
        val template = templateFor(record.templateId) ?: return
        if (s.aiBusy.isNotEmpty()) return
        if (s.apiKey.isBlank()) {
            _state.update { it.copy(aiError = "尚未配置 AI 服务 API Key。请到「设置 → AI 助手」中配置后再提问。") }
            return
        }
        val history = s.aiChat + ChatTurn("user", question)
        val messages = AiPrompts.chatMessages(template, record, s.catalog, history)
        val inputChars = messages.sumOf { it.content.length }
        AppLog.action("ai_chat_send", "model=${s.aiSettings.model} questionLen=${question.length} turns=${history.size}")
        _state.update { it.copy(aiChat = history, aiBusy = "chat", aiError = "") }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            try {
                val reply = withContext(Dispatchers.IO) { AiClient.chat(s.aiSettings, s.apiKey, messages) }
                AppLog.info("AI", "chat success chars=${reply.length} costMs=${System.currentTimeMillis() - started}")
                recordAiUsage(AiUsage.MODE_CHAT, template.name, inputChars, reply.trim().length, true, System.currentTimeMillis() - started)
                if (_state.value.current?.id == record.id) {
                    _state.update {
                        it.copy(aiChat = it.aiChat + ChatTurn("assistant", reply.trim()), aiBusy = "", aiError = "")
                    }
                } else {
                    _state.update { it.copy(aiBusy = "") }
                }
            } catch (e: Exception) {
                AppLog.error("AI", "chat failed costMs=${System.currentTimeMillis() - started}", e)
                recordAiUsage(AiUsage.MODE_CHAT, template.name, inputChars, 0, false, System.currentTimeMillis() - started)
                if (_state.value.current?.id == record.id) {
                    _state.update {
                        it.copy(
                            aiChat = it.aiChat + ChatTurn("assistant", "请求失败：${e.message ?: "未知错误"}"),
                            aiBusy = "", aiError = e.message ?: "AI 请求失败",
                        )
                    }
                } else {
                    _state.update { it.copy(aiBusy = "") }
                }
            }
        }
    }

    fun clearChat() {
        AppLog.action("ai_chat_clear", "turns=${_state.value.aiChat.size}")
        _state.update { it.copy(aiChat = emptyList(), aiError = "") }
    }

    fun dismissAi() {
        _state.update { it.copy(aiReport = null, aiStale = false, aiError = "") }
    }

    fun applyPatch(fieldId: String) {
        val s = _state.value
        val report = s.aiReport ?: return
        val patch = report.patches.firstOrNull { it.fieldId == fieldId } ?: return
        mutateCurrent { it.copy(values = it.values + (fieldId to patch.value)) }
        AppLog.action("ai_apply_patch", "field=$fieldId valueLen=${patch.value.length}")
        recordAiApplied(1)
        _state.update {
            it.copy(aiReport = report.copy(patches = report.patches.filter { p -> p.fieldId != fieldId }), aiStale = true)
        }
        showMessage("已应用「${patch.label}」的 AI 建议，请核对内容")
    }

    fun applyAllPatches() {
        val s = _state.value
        val report = s.aiReport ?: return
        if (report.patches.isEmpty()) return
        val count = report.patches.size
        mutateCurrent { rec ->
            val values = rec.values.toMutableMap()
            report.patches.forEach { values[it.fieldId] = it.value }
            rec.copy(values = values)
        }
        AppLog.action("ai_apply_all_patches", "count=$count")
        recordAiApplied(count)
        _state.update { it.copy(aiReport = report.copy(patches = emptyList()), aiStale = true) }
        showMessage("已应用 $count 条 AI 建议，请逐项核对并修改为真实内容")
    }

    fun saveAiSettings(settings: AiSettings, apiKey: String) {
        val cleaned = settings.copy(
            baseUrl = settings.baseUrl.trim(),
            model = settings.model.trim(),
            temperature = settings.temperature.coerceIn(0.0, 1.0),
        )
        runCatching {
            store.saveSettings(cleaned)
            store.saveApiKey(apiKey)
        }
        _state.update { it.copy(aiSettings = cleaned, apiKey = apiKey.trim(), aiError = "") }
        AppLog.action("ai_settings_save", "preset=${cleaned.presetId} model=${cleaned.model} temperature=${cleaned.temperature} keyProvided=${apiKey.isNotBlank()}")
        showMessage("AI 设置已保存")
    }

    suspend fun testConnection(settings: AiSettings, apiKey: String): String {
        AppLog.action("ai_test", "preset=${settings.presetId} model=${settings.model} keyProvided=${apiKey.isNotBlank()}")
        val started = System.currentTimeMillis()
        return try {
            val result = withContext(Dispatchers.IO) { AiClient.test(settings, apiKey) }
            val elapsed = System.currentTimeMillis() - started
            AppLog.info("AI", "test success model=${settings.model} costMs=$elapsed")
            recordAiUsage(AiUsage.MODE_TEST, "", 0, result.length, true, elapsed)
            result
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - started
            AppLog.error("AI", "test failed model=${settings.model} costMs=$elapsed", e)
            recordAiUsage(AiUsage.MODE_TEST, "", 0, 0, false, elapsed)
            throw e
        }
    }

    // ------------------------------------------------- online OCR / voice

    fun saveOcrSettings(settings: ToolSettings, apiKey: String) {
        val cleaned = settings.copy(baseUrl = settings.baseUrl.trim(), model = settings.model.trim())
        runCatching { store.saveOcrSettings(cleaned, apiKey) }
        _state.update { it.copy(ocrSettings = cleaned, ocrApiKey = apiKey.trim()) }
        AppLog.action("ocr_settings_save", "preset=${cleaned.presetId} model=${cleaned.model} keyProvided=${apiKey.isNotBlank()}")
        showMessage("在线 OCR 设置已保存")
    }

    fun saveVoiceSettings(settings: ToolSettings, apiKey: String) {
        val cleaned = settings.copy(baseUrl = settings.baseUrl.trim(), model = settings.model.trim())
        runCatching { store.saveVoiceSettings(cleaned, apiKey) }
        _state.update { it.copy(voiceSettings = cleaned, voiceApiKey = apiKey.trim()) }
        AppLog.action("voice_settings_save", "preset=${cleaned.presetId} model=${cleaned.model} keyProvided=${apiKey.isNotBlank()}")
        showMessage("语音输入设置已保存")
    }

    suspend fun recognizeOnline(context: Context, uri: Uri): String {
        val s = _state.value
        val settings = s.ocrSettings
        val key = s.ocrApiKey
        AppLog.action("ocr_online", "preset=${settings.presetId} model=${settings.model} keyConfigured=${key.isNotBlank()}")
        val started = System.currentTimeMillis()
        return try {
            val result = withContext(Dispatchers.IO) {
                val jpeg = OnlineOcrClient.prepareJpeg(context, uri)
                AppLog.debug("OCR", "image prepared bytes=${jpeg.size}")
                OnlineOcrClient.recognize(settings, key, jpeg)
            }
            val elapsed = System.currentTimeMillis() - started
            AppLog.info("OCR", "online success chars=${result.length} costMs=$elapsed")
            recordAiUsage(AiUsage.MODE_OCR_ONLINE, "", 0, result.length, true, elapsed)
            result
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - started
            AppLog.error("OCR", "online failed costMs=$elapsed", e)
            recordAiUsage(AiUsage.MODE_OCR_ONLINE, "", 0, 0, false, elapsed)
            throw e
        }
    }

    suspend fun transcribeVoice(audio: File): String {
        val s = _state.value
        AppLog.action("voice_transcribe", "preset=${s.voiceSettings.presetId} model=${s.voiceSettings.model} audioBytes=${audio.length()}")
        val started = System.currentTimeMillis()
        return try {
            val result = withContext(Dispatchers.IO) { VoiceClient.transcribe(s.voiceSettings, s.voiceApiKey, audio) }
            val elapsed = System.currentTimeMillis() - started
            AppLog.info("Voice", "transcribe success chars=${result.length} costMs=$elapsed")
            recordAiUsage(AiUsage.MODE_VOICE_ONLINE, "", 0, result.length, true, elapsed)
            result
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - started
            AppLog.error("Voice", "transcribe failed costMs=$elapsed", e)
            recordAiUsage(AiUsage.MODE_VOICE_ONLINE, "", 0, 0, false, elapsed)
            throw e
        }
    }

    // ------------------------------------------------------------ import/export

    fun exportCurrentJson(): String {
        val rec = _state.value.current ?: return ""
        flushSave()
        val text = RecordEngine.exportRecordJson(rec.copy(updatedAt = RecordEngine.nowIso()))
        AppLog.action("export_record_json", "record=${LogRedactor.shortId(rec.id)} chars=${text.length}")
        return text
    }

    fun exportCurrentText(): String {
        val s = _state.value
        val rec = s.current ?: return ""
        val tpl = templateFor(rec.templateId) ?: return ""
        val text = RecordEngine.formatText(rec, tpl, s.catalog)
        AppLog.action("export_record_text", "record=${LogRedactor.shortId(rec.id)} chars=${text.length}")
        return text
    }

    fun exportBackupJson(): String {
        flushSave()
        val text = RecordEngine.exportBackupJson(_state.value.records)
        AppLog.action("export_backup", "records=${_state.value.records.size} chars=${text.length}")
        return text
    }

    fun importJson(text: String) {
        AppLog.action("import_start", "chars=${text.length}")
        viewModelScope.launch {
            val message = withContext(Dispatchers.Default) {
                try {
                    val parsed = RecordEngine.parseImport(text)
                    val known = _state.value.catalog.templates.associateBy { it.id }
                    val supported = parsed.filter { it.id.isNotBlank() && known.containsKey(it.templateId) }
                    val invalid = parsed.size - supported.size
                    if (supported.isEmpty()) {
                        return@withContext "未找到可导入的病历（模板不受支持或文件为空，共 ${parsed.size} 份无法识别）"
                    }
                    val map = _state.value.records.associateBy { it.id }.toMutableMap()
                    var added = 0
                    var updated = 0
                    var skipped = 0
                    val now = RecordEngine.nowIso()
                    for (rec in supported) {
                        val normalized = rec.copy(
                            templateName = known.getValue(rec.templateId).name,
                            createdAt = rec.createdAt.ifBlank { now },
                            updatedAt = rec.updatedAt.ifBlank { now },
                            patient = rec.patient.copy(ageUnit = rec.patient.ageUnit.ifBlank { "year" }),
                        )
                        val existing = map[normalized.id]
                        when {
                            existing == null -> {
                                map[normalized.id] = normalized
                                added++
                            }
                            normalized.updatedAt > existing.updatedAt -> {
                                map[normalized.id] = normalized
                                updated++
                            }
                            else -> skipped++
                        }
                    }
                    if (added + updated == 0) {
                        return@withContext "未导入新病历：文件中的 ${supported.size} 份病历已存在或版本较旧"
                    }
                    val merged = map.values.sortedByDescending { it.updatedAt }
                    persistNow(merged)
                    _state.update { st ->
                        st.copy(records = merged, current = st.current?.let { cur -> merged.firstOrNull { it.id == cur.id } ?: cur })
                    }
                    buildString {
                        append("导入完成：新增 $added 份，更新 $updated 份")
                        if (skipped > 0) append("，跳过重复或较旧 $skipped 份")
                        if (invalid > 0) append("，忽略无法识别 $invalid 份")
                    }
                } catch (e: Exception) {
                    AppLog.error("Data", "import failed", e)
                    "导入失败：${e.message ?: "文件格式不正确"}"
                }
            }
            AppLog.info("Data", "import result=${LogRedactor.sanitize(message, 300)}")
            showMessage(message)
        }
    }

    // ----------------------------------------------------------------- updates

    fun setUpdateChannel(channel: String) {
        val value = if (channel == "beta") "beta" else "stable"
        runCatching { store.saveUpdateChannel(value) }
        _state.update { it.copy(updateChannel = value) }
        AppLog.action("update_channel", "channel=$value")
    }

    fun setAutoCheckUpdate(enabled: Boolean) {
        runCatching { store.saveAutoCheck(enabled) }
        _state.update { it.copy(autoCheckUpdate = enabled) }
        AppLog.action("auto_check_update", "enabled=$enabled")
    }

    fun checkForUpdate(manual: Boolean = true) {
        if (_state.value.updateChecking) return
        val checkChannel = _state.value.updateChannel
        AppLog.action("update_check", "channel=$checkChannel manual=$manual current=${AppVersion.display}")
        _state.update { it.copy(updateChecking = true) }
        viewModelScope.launch {
            try {
                val channel = _state.value.updateChannel
                val info = withContext(Dispatchers.IO) { UpdateClient.check(channel) }
                AppLog.info("Update", "check result available=${info.updateAvailable} latest=${info.latestVersion} build=${info.latestBuild}")
                val dl = info.download
                if (info.updateAvailable && dl != null && dl.url.isNotBlank()) {
                    _state.update {
                        it.copy(
                            updateChecking = false, updateInfo = info, showUpdateDialog = true,
                            updateError = "", updateStatus = "", updateBusy = false, updatePercent = -1,
                        )
                    }
                } else {
                    _state.update { it.copy(updateChecking = false) }
                    if (manual) {
                        showMessage("当前已是最新版本 ${AppVersion.display}（${if (channel == "beta") "测试版" else "正式版"}）")
                    }
                }
            } catch (e: Exception) {
                AppLog.error("Update", "check failed channel=$checkChannel manual=$manual", e)
                _state.update { it.copy(updateChecking = false) }
                if (manual) showMessage("检查更新失败：${e.message ?: "网络不可用"}")
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_state.value.updateBusy) return
        if (_state.value.updateInfo?.forceUpdate == true) return
        AppLog.action("update_dismiss")
        _state.update { it.copy(showUpdateDialog = false, updateError = "") }
    }

    fun startUpdate() {
        val s = _state.value
        val info = s.updateInfo ?: return
        val dl = info.download ?: return
        if (s.updateBusy || dl.url.isBlank()) return
        AppLog.action("update_download_start", "version=${info.latestVersion} build=${info.latestBuild} size=${dl.size}")
        _state.update {
            it.copy(updateBusy = true, updateError = "", updateStatus = "正在下载更新包…", updatePercent = 0)
        }
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val base = java.io.File(context.cacheDir, "updates")
                val pkg = withContext(Dispatchers.IO) {
                    UpdateClient.download(dl.url, dl.sha256, base) { done, total ->
                        val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                        val status = if (pct >= 0) {
                            "正在下载更新包… $pct%（${done / 1024 / 1024} / ${total / 1024 / 1024} MB）"
                        } else {
                            "正在下载更新包… ${done / 1024 / 1024} MB"
                        }
                        _state.update { it.copy(updatePercent = pct, updateStatus = status) }
                    }
                }
                _state.update { it.copy(updateStatus = "正在解压并校验安装包…") }
                val apk = withContext(Dispatchers.IO) { UpdateClient.extractApk(pkg, java.io.File(base, "apk")) }
                _state.update {
                    it.copy(updateBusy = false, showUpdateDialog = false, updateStatus = "", updatePercent = -1)
                }
                AppLog.info("Update", "download and extract success version=${info.latestVersion} build=${info.latestBuild} apkBytes=${apk.length()}")
                try {
                    UpdateClient.install(context, apk)
                    AppLog.action("update_install_launch", "version=${info.latestVersion} build=${info.latestBuild}")
                    showMessage("已启动系统安装程序，请按提示完成更新")
                } catch (e: Exception) {
                    AppLog.error("Update", "install launch failed", e)
                    _state.update {
                        it.copy(
                            showUpdateDialog = true,
                            updateError = "无法启动安装程序：${e.message ?: "未知错误"}。请允许本应用「安装未知应用」后重试。",
                        )
                    }
                }
            } catch (e: Exception) {
                AppLog.error("Update", "download or extract failed", e)
                _state.update {
                    it.copy(updateBusy = false, updateError = e.message ?: "更新失败，请稍后重试", updatePercent = -1)
                }
            }
        }
    }

    // -------------------------------------------------------------- appearance

    fun setThemeMode(mode: String) {
        val value = if (mode == "light" || mode == "dark") mode else "system"
        runCatching { store.saveThemeMode(value) }
        _state.update { it.copy(themeMode = value) }
        AppLog.action("theme_mode", "mode=$value")
    }

    fun setThemeColor(colorId: String) {
        runCatching { store.saveThemeColor(colorId) }
        _state.update { it.copy(themeColor = colorId) }
        AppLog.action("theme_color", "color=$colorId")
    }

    fun setNavRailOpacity(value: Float) {
        val v = (kotlin.math.round(value * 100f) / 100f).coerceIn(0.15f, 1f)
        runCatching { store.saveNavRailOpacity(v) }
        _state.update { it.copy(navRailOpacity = v) }
        AppLog.action("nav_rail_opacity", "value=$v")
    }

    fun setNavRailStyle(style: String) {
        val v = AppearanceOptions.normalizeNavStyle(style)
        runCatching { store.saveNavRailStyle(v) }
        _state.update { it.copy(navRailStyle = v) }
        AppLog.action("nav_rail_style", "style=$v")
    }

    fun setNavFloatingPosition(x: Float, y: Float) {
        val nx = x.coerceIn(0f, 1f)
        val ny = y.coerceIn(0f, 1f)
        runCatching { store.saveNavFloatingPosition(nx, ny) }
        _state.update { it.copy(navFloatingX = nx, navFloatingY = ny) }
    }

    fun setPureBlackMode(mode: String) {
        val v = AppearanceOptions.normalizePureBlackMode(mode)
        runCatching { store.savePureBlackMode(v) }
        _state.update { it.copy(pureBlackMode = v) }
        AppLog.action("pure_black_mode", "mode=$v oled=${_state.value.oledDetected}")
    }

    fun setGlassStyle(style: String) {
        val v = AppearanceOptions.normalizeGlass(style)
        runCatching { store.saveGlassStyle(v) }
        _state.update { it.copy(glassStyle = v) }
        AppLog.action("glass_style", "style=$v")
    }

    // ------------------------------------------------------------------- terms

    fun acceptTerms() {
        val version = _state.value.termsDoc.version
        if (version.isBlank()) return
        runCatching { store.saveAcceptedTermsVersion(version) }
        _state.update { it.copy(termsAccepted = true) }
        AppLog.action("terms_accept", "version=$version")
    }

    // -------------------------------------------------------------------- sync

    fun saveSyncSetup(config: SyncConfig, webdavPassword: String?, s3AccessKey: String?, s3SecretKey: String?) {
        val cleaned = config.copy(
            webdavUrl = config.webdavUrl.trim(),
            webdavUsername = config.webdavUsername.trim(),
            remoteDir = config.remoteDir.trim().trim('/').ifEmpty { "easycase-sync" },
            s3Endpoint = config.s3Endpoint.trim(),
            s3Region = config.s3Region.trim().ifEmpty { "us-east-1" },
            s3Bucket = config.s3Bucket.trim(),
            s3Prefix = config.s3Prefix.trim().trim('/'),
        )
        val existing = runCatching { store.loadSyncSecrets() }.getOrDefault(SyncSecrets())
        val next = SyncSecrets(
            webdavPassword = if (webdavPassword != null) webdavPassword else existing.webdavPassword,
            s3AccessKey = if (s3AccessKey != null) s3AccessKey.trim() else existing.s3AccessKey,
            s3SecretKey = if (s3SecretKey != null) s3SecretKey.trim() else existing.s3SecretKey,
        )
        runCatching {
            store.saveSyncConfig(cleaned)
            store.saveSyncSecrets(next)
        }
        AppLog.action(
            "sync_setup_save",
            "provider=${cleaned.provider} records=${cleaned.syncRecords} settings=${cleaned.syncSettings} apiKeys=${cleaned.syncApiKeys} aiUsage=${cleaned.syncAiUsage} auto=${cleaned.autoSync} " +
                "webdavPasswordProvided=${webdavPassword != null} s3AccessKeyProvided=${s3AccessKey != null} s3SecretKeyProvided=${s3SecretKey != null}",
        )
        _state.update {
            it.copy(
                syncConfig = cleaned,
                webdavPasswordSaved = next.webdavPassword.isNotBlank(),
                s3SecretSaved = next.s3SecretKey.isNotBlank(),
                syncError = "",
            )
        }
    }

    fun testSync() {
        val s = _state.value
        val config = s.syncConfig
        if (s.syncBusy) return
        if (config.provider == "none") {
            _state.update { it.copy(syncError = "请先选择同步方式（WebDAV 或 S3）并保存") }
            return
        }
        AppLog.action("sync_test", "provider=${config.provider}")
        _state.update { it.copy(syncBusy = true, syncError = "", syncMessage = "") }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                runCatching { RemoteSyncClient(config, store.loadSyncSecrets()).testConnection() }
            }
            result.onSuccess {
                AppLog.info("Sync", "test success provider=${config.provider} costMs=${System.currentTimeMillis() - started}")
                _state.update { it.copy(syncBusy = false, syncMessage = "连接成功：已通过远端读写校验") }
            }.onFailure { e ->
                AppLog.error("Sync", "test failed provider=${config.provider} costMs=${System.currentTimeMillis() - started}", e)
                _state.update { it.copy(syncBusy = false, syncError = "连接失败：${e.message ?: "网络不可用"}") }
            }
        }
    }

    fun syncNow(manual: Boolean = true) {
        val s = _state.value
        val config = s.syncConfig
        if (s.syncBusy) return
        if (config.provider == "none") {
            if (manual) _state.update { it.copy(syncError = "请先选择同步方式（WebDAV 或 S3）并保存") }
            return
        }
        if (!config.syncRecords && !config.syncSettings && !config.syncAiUsage) {
            _state.update { it.copy(syncError = "请至少勾选「同步病历」「同步设置」或「同步 AI 用量」") }
            return
        }
        val localSettings = SyncService.currentSettings(
            s.aiSettings, s.themeMode, s.themeColor, s.updateChannel, s.autoCheckUpdate,
            syncApiKeys = config.syncApiKeys,
            aiApiKey = s.apiKey, ocrApiKey = s.ocrApiKey, voiceApiKey = s.voiceApiKey,
        )
        AppLog.action("sync_start", "provider=${config.provider} manual=$manual records=${s.records.size} syncRecords=${config.syncRecords} syncSettings=${config.syncSettings} syncAiUsage=${config.syncAiUsage} aiDevices=${s.aiUsage.devices.size}")
        _state.update { it.copy(syncBusy = true, syncError = "", syncMessage = if (manual) "正在同步…" else it.syncMessage) }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val secrets = store.loadSyncSecrets()
                    val updatedAt = store.loadSettingsUpdatedAt()
                    SyncService.sync(config, secrets, s.records, localSettings, updatedAt, deletedRecords, s.aiUsage)
                }
            }
            result.onSuccess { run ->
                val merged = run.mergedRecords
                val mergedDeleted = run.mergedDeleted
                val applied = run.appliedSettings
                val mergedAiUsage = run.mergedAiUsage
                if (merged != null) runCatching { store.saveCases(merged) }
                if (mergedAiUsage != null) runCatching { store.saveAiUsage(mergedAiUsage) }
                if (mergedDeleted != null) {
                    deletedRecords = mergedDeleted
                    runCatching { store.saveDeletedRecords(mergedDeleted) }
                }
                if (applied != null) {
                    runCatching { store.applySyncedSettings(applied, run.appliedSettingsUpdatedAt ?: RecordEngine.nowIso()) }
                }
                val now = RecordEngine.nowIso()
                runCatching { store.saveLastSync(now) }
                // API keys arrive only when the sending device enabled API Key sync; empty keys keep local values.
                if (applied != null && applied.apiKeysIncluded) {
                    if (applied.aiApiKey.isNotBlank()) runCatching { store.saveApiKey(applied.aiApiKey) }
                    if (applied.ocrApiKey.isNotBlank()) runCatching { store.saveOcrApiKey(applied.ocrApiKey) }
                    if (applied.voiceApiKey.isNotBlank()) runCatching { store.saveVoiceApiKey(applied.voiceApiKey) }
                }
                _state.update { st ->
                    val nextRecords = merged ?: st.records
                    val nextMode = applied?.themeMode?.let { m -> if (m == "light" || m == "dark") m else "system" } ?: st.themeMode
                    st.copy(
                        syncBusy = false,
                        syncError = "",
                        syncMessage = run.outcome.message,
                        lastSyncAt = now,
                        aiUsage = mergedAiUsage ?: st.aiUsage,
                        records = nextRecords,
                        current = st.current?.let { cur -> nextRecords.firstOrNull { it.id == cur.id } ?: cur },
                        aiSettings = if (applied != null) {
                            AiSettings(applied.aiPresetId, applied.aiBaseUrl, applied.aiModel, applied.aiTemperature.coerceIn(0.0, 1.0))
                        } else st.aiSettings,
                        apiKey = if (applied?.apiKeysIncluded == true && applied.aiApiKey.isNotBlank()) applied.aiApiKey.trim() else st.apiKey,
                        ocrApiKey = if (applied?.apiKeysIncluded == true && applied.ocrApiKey.isNotBlank()) applied.ocrApiKey.trim() else st.ocrApiKey,
                        voiceApiKey = if (applied?.apiKeysIncluded == true && applied.voiceApiKey.isNotBlank()) applied.voiceApiKey.trim() else st.voiceApiKey,
                        themeMode = nextMode,
                        themeColor = applied?.themeColor ?: st.themeColor,
                        updateChannel = applied?.let { if (it.updateChannel == "beta") "beta" else "stable" } ?: st.updateChannel,
                        autoCheckUpdate = applied?.autoCheckUpdate ?: st.autoCheckUpdate,
                    )
                }
                AppLog.info(
                    "Sync",
                    "sync success provider=${config.provider} mergedRecords=${merged?.size} tombstones=${mergedDeleted?.size} " +
                        "deletedApplied=${run.outcome.deletedApplied} remoteDeletedRemoved=${run.outcome.remoteDeletedRemoved} appliedSettings=${applied != null} " +
                        "aiDevices=${mergedAiUsage?.devices?.size ?: "-"} " +
                        "costMs=${System.currentTimeMillis() - started} message=${LogRedactor.sanitize(run.outcome.message, 200)}",
                )
                if (manual) showMessage(run.outcome.message)
            }.onFailure { e ->
                AppLog.error("Sync", "sync failed provider=${config.provider} manual=$manual costMs=${System.currentTimeMillis() - started}", e)
                _state.update { it.copy(syncBusy = false, syncError = "同步失败：${e.message ?: "网络不可用"}") }
                if (manual) showMessage("同步失败：${e.message ?: "网络不可用"}")
            }
        }
    }

    // ------------------------------------------------- online record management

    private var onlineRemoteRecords: List<CaseRecord> = emptyList()
    private var onlineRemoteDeleted: List<DeletedRecord> = emptyList()

    private fun onlineConfigError(config: SyncConfig): String? =
        if (config.provider == "webdav" || config.provider == "s3") null
        else "请先选择并保存同步方式（WebDAV 或 S3）"

    fun refreshOnline() {
        val s = _state.value
        if (s.onlineBusy) return
        val config = s.syncConfig
        val cfgError = onlineConfigError(config)
        if (cfgError != null) {
            _state.update { it.copy(onlineError = cfgError, onlineMessage = "") }
            return
        }
        val localRecords = s.records
        val localDeleted = deletedRecords
        AppLog.action("online_refresh", "provider=${config.provider} local=${localRecords.size}")
        _state.update { it.copy(onlineBusy = true, onlineError = "", onlineMessage = "") }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val secrets = store.loadSyncSecrets()
                    SyncService.loadOnline(config, secrets, localRecords, localDeleted)
                }
            }
            result.onSuccess { r ->
                onlineRemoteRecords = r.remoteRecords
                onlineRemoteDeleted = r.remoteDeleted
                AppLog.info(
                    "Online",
                    "refresh success local=${localRecords.size} localOnly=${r.diff.localOnly} cloudOnly=${r.diff.cloudOnly} same=${r.diff.same} different=${r.diff.different}",
                )
                val msg = "已加载在线病历：共 ${r.diff.total} 份（仅本地 ${r.diff.localOnly} · 仅云端 ${r.diff.cloudOnly} · 一致 ${r.diff.same} · 不一致 ${r.diff.different}）"
                _state.update {
                    it.copy(
                        onlineBusy = false,
                        onlineLoaded = true,
                        onlineDiff = r.diff,
                        onlineMessage = msg,
                        onlineError = "",
                    )
                }
                showMessage(msg)
            }.onFailure { e ->
                AppLog.error("Online", "refresh failed provider=${config.provider}", e)
                _state.update {
                    it.copy(onlineBusy = false, onlineError = "加载在线病历失败：${e.message ?: "网络不可用"}")
                }
            }
        }
    }

    private fun runOnlineOperation(
        actionName: String,
        recordId: String,
        block: (SyncConfig, SyncSecrets, List<CaseRecord>, List<DeletedRecord>) -> SyncService.OnlineOperationResult,
    ) {
        val s = _state.value
        if (s.onlineBusy) return
        val config = s.syncConfig
        val cfgError = onlineConfigError(config)
        if (cfgError != null) {
            _state.update { it.copy(onlineError = cfgError, onlineMessage = "") }
            return
        }
        val localRecords = s.records
        val localDeleted = deletedRecords
        AppLog.action(actionName, "record=${LogRedactor.shortId(recordId)} provider=${config.provider}")
        _state.update { it.copy(onlineBusy = true, onlineError = "", onlineMessage = "") }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val secrets = store.loadSyncSecrets()
                    block(config, secrets, localRecords, localDeleted)
                }
            }
            result.onSuccess { r ->
                val nextRecords = (r.localRecords ?: localRecords).sortedByDescending { it.updatedAt }
                val nextDeleted = r.localDeleted ?: localDeleted
                if (r.localRecords != null) {
                    runCatching { store.saveCases(nextRecords) }
                }
                if (nextDeleted != localDeleted) {
                    deletedRecords = nextDeleted
                    runCatching { store.saveDeletedRecords(nextDeleted) }
                }
                onlineRemoteRecords = r.remoteRecords
                onlineRemoteDeleted = r.remoteDeleted
                AppLog.info(
                    "Online",
                    "$actionName success record=${LogRedactor.shortId(recordId)} local=${nextRecords.size} localOnly=${r.diff.localOnly} cloudOnly=${r.diff.cloudOnly} same=${r.diff.same} different=${r.diff.different}",
                )
                _state.update { st ->
                    st.copy(
                        onlineBusy = false,
                        onlineLoaded = true,
                        onlineDiff = r.diff,
                        onlineMessage = r.message,
                        onlineError = "",
                        records = nextRecords,
                    )
                }
                showMessage(r.message)
            }.onFailure { e ->
                AppLog.error("Online", "$actionName failed record=${LogRedactor.shortId(recordId)} provider=${config.provider}", e)
                _state.update {
                    it.copy(onlineBusy = false, onlineError = "操作失败：${e.message ?: "网络不可用"}")
                }
            }
        }
    }

    fun uploadOnlineRecord(recordId: String) =
        runOnlineOperation("online_upload", recordId) { c, s, l, d -> SyncService.uploadOnlineRecord(c, s, l, d, recordId) }

    fun pullOnlineRecord(recordId: String) =
        runOnlineOperation("online_pull", recordId) { c, s, l, d -> SyncService.pullOnlineRecord(c, s, l, d, recordId) }

    fun deleteOnlineRecord(recordId: String) =
        runOnlineOperation("online_delete", recordId) { c, s, l, d -> SyncService.deleteOnlineRecord(c, s, l, d, recordId) }

    /** Applies non-secret settings from a PC-generated QR sync code (ECASE1:...). Returns a summary message. */
    fun applyQrSync(raw: String): String {
        AppLog.action("qr_sync_apply", "chars=${raw.length}")
        val payload = QrSync.decode(raw)
        val d = payload.s
        val applied = mutableListOf<String>()
        if (d.tm.isNotEmpty()) {
            val mode = if (d.tm == "light" || d.tm == "dark") d.tm else "system"
            runCatching { store.saveThemeMode(mode) }
            _state.update { it.copy(themeMode = mode) }
            applied += "外观模式"
        }
        if (d.tc.isNotEmpty() && ThemeColorPresets.any { it.id == d.tc }) {
            runCatching { store.saveThemeColor(d.tc) }
            _state.update { it.copy(themeColor = d.tc) }
            applied += "主题颜色"
        }
        if (d.ap.isNotEmpty() || d.au.isNotEmpty() || d.am.isNotEmpty() || d.at != null) {
            val cur = _state.value.aiSettings
            val next = cur.copy(
                presetId = d.ap.ifEmpty { cur.presetId },
                baseUrl = d.au.ifEmpty { cur.baseUrl },
                model = d.am.ifEmpty { cur.model },
                temperature = (d.at ?: cur.temperature).coerceIn(0.0, 1.0),
            )
            runCatching { store.saveSettings(next) }
            _state.update { it.copy(aiSettings = next) }
            applied += "AI 接口"
        }
        if (d.uc.isNotEmpty() || d.ac != null) {
            if (d.uc.isNotEmpty()) {
                val channel = if (d.uc == "beta") "beta" else "stable"
                runCatching { store.saveUpdateChannel(channel) }
                _state.update { it.copy(updateChannel = channel) }
            }
            if (d.ac != null) {
                runCatching { store.saveAutoCheck(d.ac) }
                _state.update { it.copy(autoCheckUpdate = d.ac) }
            }
            applied += "版本更新"
        }
        if (d.ak.isNotBlank() || d.ok.isNotBlank() || d.vk.isNotBlank()) {
            if (d.ak.isNotBlank()) runCatching { store.saveApiKey(d.ak) }
            if (d.ok.isNotBlank()) runCatching { store.saveOcrApiKey(d.ok) }
            if (d.vk.isNotBlank()) runCatching { store.saveVoiceApiKey(d.vk) }
            _state.update {
                it.copy(
                    apiKey = d.ak.ifBlank { it.apiKey }.trim(),
                    ocrApiKey = d.ok.ifBlank { it.ocrApiKey }.trim(),
                    voiceApiKey = d.vk.ifBlank { it.voiceApiKey }.trim(),
                )
            }
            applied += "API Key"
        }
        if (d.wp.isNotBlank() || d.ka.isNotBlank() || d.ks.isNotBlank()) {
            val cur = runCatching { store.loadSyncSecrets() }.getOrDefault(SyncSecrets())
            val next = SyncSecrets(
                webdavPassword = d.wp.ifBlank { cur.webdavPassword },
                s3AccessKey = d.ka.ifBlank { cur.s3AccessKey },
                s3SecretKey = d.ks.ifBlank { cur.s3SecretKey },
            )
            runCatching { store.saveSyncSecrets(next) }
            _state.update { it.copy(webdavPasswordSaved = next.webdavPassword.isNotBlank(), s3SecretSaved = next.s3SecretKey.isNotBlank()) }
            applied += "同步密码/密钥"
        }
        if (d.op.isNotEmpty() || d.ou.isNotEmpty() || d.om.isNotEmpty()) {
            val cur = _state.value.ocrSettings
            val next = cur.copy(presetId = d.op.ifEmpty { cur.presetId }, baseUrl = d.ou.ifEmpty { cur.baseUrl }, model = d.om.ifEmpty { cur.model })
            runCatching { store.saveOcrSettings(next, null) }
            _state.update { it.copy(ocrSettings = next) }
            applied += "在线 OCR"
        }
        if (d.vp.isNotEmpty() || d.vu.isNotEmpty() || d.vm.isNotEmpty()) {
            val cur = _state.value.voiceSettings
            val next = cur.copy(presetId = d.vp.ifEmpty { cur.presetId }, baseUrl = d.vu.ifEmpty { cur.baseUrl }, model = d.vm.ifEmpty { cur.model })
            runCatching { store.saveVoiceSettings(next, null) }
            _state.update { it.copy(voiceSettings = next) }
            applied += "语音输入"
        }
        if (d.sp.isNotEmpty()) {
            val cur = _state.value.syncConfig
            val next = cur.copy(
                provider = d.sp,
                webdavUrl = d.wu.ifEmpty { cur.webdavUrl },
                webdavUsername = d.wn.ifEmpty { cur.webdavUsername },
                remoteDir = d.wd.ifEmpty { cur.remoteDir },
                s3Endpoint = d.se.ifEmpty { cur.s3Endpoint },
                s3Region = d.sr.ifEmpty { cur.s3Region },
                s3Bucket = d.sb.ifEmpty { cur.s3Bucket },
                s3Prefix = d.sx.ifEmpty { cur.s3Prefix },
                s3PathStyle = d.sl ?: cur.s3PathStyle,
                syncRecords = d.rr ?: cur.syncRecords,
                syncSettings = d.rs ?: cur.syncSettings,
                syncApiKeys = d.sk ?: cur.syncApiKeys,
                syncAiUsage = d.ru ?: cur.syncAiUsage,
                autoSync = d.ra ?: cur.autoSync,
            )
            runCatching { store.saveSyncConfig(next) }
            _state.update { it.copy(syncConfig = next) }
            applied += "同步配置"
        }
        if (applied.isEmpty()) {
            AppLog.info("Sync", "qr sync no applicable settings")
            return "同步码中没有可应用于本机的设置"
        }
        val hasKeys = d.ak.isNotBlank() || d.ok.isNotBlank() || d.vk.isNotBlank() || d.wp.isNotBlank() || d.ka.isNotBlank() || d.ks.isNotBlank()
        AppLog.info("Sync", "qr sync applied categories=${applied.joinToString(",")} hasKeys=$hasKeys")
        val msg = "已从电脑同步：" + applied.joinToString("、") + "。" +
            if (hasKeys) "包含 API Key 与同步密码/密钥，可直接使用 AI 与同步。" else "本次同步码未包含 API Key 或同步密码/密钥，需要时请在本机单独填写。"
        showMessage(msg)
        return msg
    }

    // -------------------------------------------------------- AI guided consultation

    private fun persistConsultDrafts(drafts: Map<String, String>) {
        val current = _state.value.current ?: return
        val clean = drafts.filterKeys { it.isNotBlank() }.filterValues { it.isNotBlank() }.mapValues { it.value.take(4000) }
        val oldStored = ConsultLog.parseDrafts(current.values[ConsultLog.DRAFTS_KEY])
        val oldHpi = current.values[ConsultLog.DRAFT_KEY].orEmpty()
        val newHpi = clean["hpi.story"].orEmpty()
        if (oldStored == clean && oldHpi == newHpi) return
        val encoded = ConsultLog.encodeDrafts(clean)
        mutateCurrent {
            it.copy(values = it.values + (ConsultLog.DRAFTS_KEY to encoded) + (ConsultLog.DRAFT_KEY to newHpi))
        }
    }

    fun consultUpdateDraft(fieldId: String, text: String) {
        if (_state.value.screen != Screen.CONSULT || fieldId.isBlank()) return
        val next = _state.value.consultDrafts.toMutableMap()
        next[fieldId] = text.take(4000)
        _state.update { it.copy(consultDrafts = next) }
        consultDraftJob?.cancel()
        consultDraftJob = viewModelScope.launch {
            delay(450)
            persistConsultDrafts(_state.value.consultDrafts)
        }
    }

    private fun requestConsultNext(log: List<ConsultEntry>, retryHint: String = "") {
        val s = _state.value
        val record = s.current ?: return
        val template = templateFor(record.templateId) ?: return
        val draftAtRequest = s.consultDrafts
        val targets = ConsultTargets.targets(template, record)
        val targetIds = targets.map { it.fieldId }.toSet()
        AppLog.info("Consult", "request_next record=${LogRedactor.shortId(record.id)} asked=${log.size} retry=${retryHint.isNotBlank()} draftFields=${draftAtRequest.count { it.value.isNotBlank() }}")
        val messages = AiPrompts.consultMessages(template, record, s.catalog, log, draftAtRequest, retryHint)
        val settings = s.aiSettings
        val key = s.apiKey
        _state.update { it.copy(consultBusy = true, consultError = "") }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                fun consultChat(msgs: List<ChatTurn>): String {
                    val callStarted = System.currentTimeMillis()
                    val inputChars = msgs.sumOf { it.content.length }
                    return try {
                        val content = AiClient.chat(settings, key, msgs)
                        recordAiUsage(AiUsage.MODE_CONSULT, template.name, inputChars, content.length, true, System.currentTimeMillis() - callStarted)
                        content
                    } catch (e: Exception) {
                        recordAiUsage(AiUsage.MODE_CONSULT, template.name, inputChars, 0, false, System.currentTimeMillis() - callStarted)
                        throw e
                    }
                }
                runCatching {
                    val asked = log.map { it.question }
                    var content = consultChat(messages)
                    var step = AiParser.parseConsult(content)
                    if (!step.finished && ConsultRules.needsRetry(step.question, asked)) {
                        // 模型重复提问或一次问了多个问题时，自动要求重试一次（仅一问、且不重复）。
                        val retryMessages = AiPrompts.consultMessages(
                            template, record, s.catalog, log, draftAtRequest,
                            "上一轮问题与已问过的问题重复，或一次包含了多个问题。请只提出一个尚未问过的单一问题（按现病史→专科问诊→既往史→个人史→婚育史/月经史→家族史顺序推进），并更新 drafts；如果采集范围内章节已覆盖，请直接 finished=true，不要继续重复提问。",
                        )
                        content = consultChat(retryMessages)
                        step = AiParser.parseConsult(content)
                    }
                    if (!step.finished) {
                        val stillBad = ConsultRules.needsRetry(step.question, asked)
                        val draftForStep = draftAtRequest.filterValues { it.isNotBlank() } + step.drafts.filterValues { it.isNotBlank() }
                        val fallback = if (stillBad) ConsultRules.nextFallbackQuestion(asked) else null
                        val fieldFallback = if (stillBad && fallback == null) ConsultTargets.nextFieldFallback(targets, draftForStep, asked) else null
                        val nextFallback = fallback ?: fieldFallback
                        if (log.size >= ConsultRules.MAX_QUESTIONS ||
                            (stillBad && nextFallback == null)
                        ) {
                            // 模型持续重复/多问或已达到最大问题数：自动结束，避免无限重复。
                            step = ConsultStep(
                                stage = "问诊小结",
                                question = "已完成本次问诊范围内的主要信息采集。",
                                options = emptyList(),
                                finished = true,
                                summary = ConsultRules.autoFinishedSummary(log.size),
                                draft = draftForStep["hpi.story"].orEmpty(),
                                drafts = draftForStep,
                            )
                        } else if (nextFallback != null) {
                            // 模型仍重复时，由本地按未覆盖的维度/字段给出下一个确定的问题，保证继续推进。
                            step = ConsultStep(
                                stage = nextFallback.stage,
                                question = nextFallback.question,
                                options = nextFallback.options,
                                finished = false,
                                summary = "",
                                draft = draftForStep["hpi.story"].orEmpty(),
                                drafts = draftForStep,
                            )
                        }
                    }
                    step
                }
            }
            result.onSuccess { step ->
                val currentState = _state.value
                if (currentState.current?.id == record.id) {
                    val currentDrafts = currentState.consultDrafts
                    val mergedRaw = ConsultTargets.mergeDrafts(draftAtRequest, step.drafts, currentDrafts)
                    val merged = mergedRaw.filterKeys { it in targetIds }.mapValues { it.value.take(4000) }
                    val nextStep = step.copy(drafts = merged, draft = merged["hpi.story"].orEmpty())
                    AppLog.info(
                        "Consult",
                        "next success asked=${log.size} finished=${nextStep.finished} stage=${nextStep.stage} questionLen=${nextStep.question.length} " +
                            "options=${nextStep.options.size} draftFields=${merged.count { it.value.isNotBlank() }}",
                    )
                    _state.update {
                        it.copy(
                            consultBusy = false,
                            consultError = "",
                            consultStep = nextStep,
                            consultDrafts = merged,
                        )
                    }
                    if (merged != currentDrafts) persistConsultDrafts(merged)
                } else {
                    _state.update { it.copy(consultBusy = false) }
                }
            }.onFailure { e ->
                AppLog.error("Consult", "next failed asked=${log.size}", e)
                if (_state.value.current?.id == record.id) {
                    _state.update { it.copy(consultBusy = false, consultError = e.message ?: "AI 请求失败，请稍后重试。") }
                } else {
                    _state.update { it.copy(consultBusy = false) }
                }
            }
        }
    }

    fun consultStart() {
        val s = _state.value
        val record = s.current ?: return
        if (s.consultBusy) return
        if (s.apiKey.isBlank()) {
            _state.update {
                it.copy(consultError = "尚未配置 AI 服务 API Key。请到「设置 → AI 助手」配置后再使用智能问诊；未配置时仍可使用「引导式采集」。")
            }
            return
        }
        if (record.values["chief.complaint"].isNullOrBlank()) {
            _state.update { it.copy(consultError = "请先填写主诉，再开始 AI 智能问诊。") }
            return
        }
        val storedDrafts = ConsultLog.loadDrafts(record.values[ConsultLog.DRAFTS_KEY], record.values[ConsultLog.DRAFT_KEY])
        AppLog.action("consult_start", "record=${LogRedactor.shortId(record.id)} existingLog=${ConsultLog.parse(record.values[ConsultLog.KEY]).size} storedFields=${storedDrafts.size}")
        if (s.consultDrafts.isEmpty() && storedDrafts.isNotEmpty()) {
            _state.update { it.copy(consultDrafts = storedDrafts) }
        }
        requestConsultNext(ConsultLog.parse(record.values[ConsultLog.KEY]))
    }

    fun consultSubmit(question: String, answer: String) {
        val rec = _state.value.current ?: return
        val text = answer.trim()
        if (text.isEmpty() || _state.value.consultBusy) return
        val log = ConsultLog.parse(rec.values[ConsultLog.KEY]) + ConsultEntry(
            question = question.trim(),
            answer = text,
            topic = _state.value.consultStep?.stage.orEmpty(),
        )
        AppLog.action("consult_submit", "record=${LogRedactor.shortId(rec.id)} index=${log.size} questionLen=${question.trim().length} answerLen=${text.length} draftFields=${_state.value.consultDrafts.count { it.value.isNotBlank() }}")
        consultDraftJob?.cancel()
        persistConsultDrafts(_state.value.consultDrafts)
        mutateCurrent { it.copy(values = it.values + (ConsultLog.KEY to ConsultLog.encode(log))) }
        requestConsultNext(log)
    }

    fun consultRetry() {
        val rec = _state.value.current ?: return
        if (_state.value.consultBusy) return
        AppLog.action("consult_retry", "record=${LogRedactor.shortId(rec.id)}")
        consultDraftJob?.cancel()
        persistConsultDrafts(_state.value.consultDrafts)
        requestConsultNext(ConsultLog.parse(rec.values[ConsultLog.KEY]))
    }

    fun consultRestart() {
        if (_state.value.consultBusy) return
        AppLog.action("consult_restart", "record=${LogRedactor.shortId(_state.value.current?.id)}")
        consultDraftJob?.cancel()
        mutateCurrent { it.copy(values = it.values - ConsultLog.KEY - ConsultLog.DRAFT_KEY - ConsultLog.DRAFTS_KEY) }
        _state.update { it.copy(consultStep = null, consultError = "", consultDrafts = emptyMap()) }
        consultStart()
    }

    fun consultApplyDrafts(drafts: Map<String, String>, closeAfter: Boolean = false) {
        val s = _state.value
        val record = s.current ?: return
        val template = templateFor(record.templateId) ?: return
        val targets = ConsultTargets.targets(template, record)
        val updates = ConsultTargets.buildApplyUpdates(targets, drafts)
        if (updates.isEmpty()) {
            showMessage("问诊草稿为空，请先填写或等待 AI 生成草稿")
            return
        }
        val clean = drafts.filterKeys { it in updates.keys }.mapValues { it.value.trim().take(4000) }
        AppLog.action("consult_apply_draft", "fields=${updates.size} chars=${updates.values.sumOf { it.length }} closeAfter=$closeAfter")
        consultDraftJob?.cancel()
        val encoded = ConsultLog.encodeDrafts(clean)
        val hpi = updates["hpi.story"].orEmpty()
        mutateCurrent {
            it.copy(values = it.values + updates + mapOf(ConsultLog.DRAFTS_KEY to encoded, ConsultLog.DRAFT_KEY to hpi))
        }
        _state.update { it.copy(consultDrafts = clean) }
        flushSave()
        if (closeAfter) {
            _state.update { it.copy(screen = Screen.EDITOR, consultError = "") }
            showMessage("已写入 ${updates.size} 个字段，可在病历编辑页继续核对修改")
        } else {
            showMessage("已写入 ${updates.size} 个字段，可返回病历编辑页继续核对修改")
        }
    }

    // ----------------------------------------------------------------- messaging

    fun showMessage(message: String) {
        _state.update { it.copy(snackbar = message, snackbarSeq = it.snackbarSeq + 1) }
    }

    fun consumeSnackbar() {
        _state.update { it.copy(snackbar = "") }
    }
}
