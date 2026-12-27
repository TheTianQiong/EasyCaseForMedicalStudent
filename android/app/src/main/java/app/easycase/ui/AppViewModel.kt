package app.easycase.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.easycase.core.AiClient
import app.easycase.core.AiException
import app.easycase.core.AiParser
import app.easycase.core.AiPrompts
import app.easycase.core.AppVersion
import app.easycase.core.LocalStore
import app.easycase.core.RecordEngine
import app.easycase.core.UpdateCheckDto
import app.easycase.core.UpdateClient
import app.easycase.data.AiReport
import app.easycase.data.AiSettings
import app.easycase.data.AppJson
import app.easycase.data.CaseRecord
import app.easycase.data.Catalog
import app.easycase.data.ChatTurn
import app.easycase.data.PatientInfo
import app.easycase.data.Template
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { HOME, TEMPLATES, SETTINGS, EDITOR }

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

    init {
        try {
            val catalogText = app.assets.open("catalog.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val catalog = AppJson.decodeFromString(Catalog.serializer(), catalogText)
            val records = store.loadCases().sortedByDescending { it.updatedAt }
            _state.value = AppState(
                loading = false,
                catalog = catalog,
                records = records,
                aiSettings = store.loadSettings(),
                apiKey = store.loadApiKey(),
                updateChannel = store.loadUpdateChannel(),
                autoCheckUpdate = store.loadAutoCheck(),
            )
            if (_state.value.autoCheckUpdate) {
                viewModelScope.launch {
                    delay(1500)
                    checkForUpdate(manual = false)
                }
            }
        } catch (e: Exception) {
            _state.value = AppState(loading = false, fatalError = "初始化失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun templateFor(templateId: String): Template? = _state.value.catalog.templates.firstOrNull { it.id == templateId }

    // ---------------------------------------------------------------- navigation

    fun navigateTab(screen: Screen) {
        if (screen == Screen.EDITOR) return
        saveJob?.cancel()
        if (_state.value.screen == Screen.EDITOR) {
            flushSave()
            _state.update {
                it.copy(
                    screen = screen, current = null, aiReport = null, aiStale = false,
                    aiChat = emptyList(), aiError = "", aiBusy = "", records = it.records.sortedByDescending { r -> r.updatedAt },
                )
            }
        } else {
            _state.update { it.copy(screen = screen) }
        }
    }

    fun goBack() {
        when (_state.value.screen) {
            Screen.EDITOR -> navigateTab(Screen.HOME)
            Screen.TEMPLATES, Screen.SETTINGS -> _state.update { it.copy(screen = Screen.HOME) }
            Screen.HOME -> Unit
        }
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
            )
        }
        persistNow(_state.value.records)
    }

    fun openRecord(id: String) {
        val record = _state.value.records.firstOrNull { it.id == id } ?: return
        flushSave()
        _state.update {
            it.copy(
                screen = Screen.EDITOR, current = record, aiReport = null, aiStale = false,
                aiChat = emptyList(), aiError = "", aiBusy = "",
            )
        }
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
        showMessage("已填入 $count 项正常结果，请结合查体实际修改异常项")
    }

    fun clearSection(sectionId: String) {
        val rec = _state.value.current ?: return
        val tpl = templateFor(rec.templateId) ?: return
        val section = tpl.sections.firstOrNull { it.id == sectionId } ?: return
        val ids = section.fields.map { it.id }.toSet()
        mutateCurrent { it.copy(values = it.values.filterKeys { key -> key !in ids }) }
        showMessage("已清空「${section.title}」")
    }

    /** Generates a draft for 现病史 from the guided inputs; returns true if text was written. */
    fun generateHpi(): String {
        val rec = _state.value.current ?: return ""
        val text = RecordEngine.composeHpi(rec.values)
        if (text.isNotBlank()) {
            mutateCurrent { it.copy(values = it.values + ("hpi.story" to text)) }
        }
        return text
    }

    fun setStatus(status: String) {
        mutateCurrent { it.copy(status = status) }
        showMessage(if (status == "completed") "已标记为已完成" else "已恢复为草稿")
    }

    // ---------------------------------------------------------------- saving

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(350)
            val snapshot = _state.value.records
            withContext(Dispatchers.IO) {
                runCatching { store.saveCases(snapshot) }
            }
        }
    }

    private fun persistNow(records: List<CaseRecord>) {
        runCatching { store.saveCases(records) }
    }

    fun flushSave() {
        saveJob?.cancel()
        saveJob = null
        runCatching { store.saveCases(_state.value.records) }
    }

    override fun onCleared() {
        flushSave()
        super.onCleared()
    }

    // ---------------------------------------------------------------------- AI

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
        _state.update { it.copy(aiBusy = mode, aiError = "") }
        viewModelScope.launch {
            try {
                val content = withContext(Dispatchers.IO) { AiClient.chat(settings, key, messages) }
                val report = withContext(Dispatchers.Default) { AiParser.parse(content, mode, template) }
                if (_state.value.current?.id == record.id) {
                    _state.update { it.copy(aiBusy = "", aiError = "", aiReport = report, aiStale = false) }
                } else {
                    _state.update { it.copy(aiBusy = "") }
                }
            } catch (e: Exception) {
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
        _state.update { it.copy(aiChat = history, aiBusy = "chat", aiError = "") }
        viewModelScope.launch {
            try {
                val reply = withContext(Dispatchers.IO) { AiClient.chat(s.aiSettings, s.apiKey, messages) }
                if (_state.value.current?.id == record.id) {
                    _state.update {
                        it.copy(aiChat = it.aiChat + ChatTurn("assistant", reply.trim()), aiBusy = "", aiError = "")
                    }
                } else {
                    _state.update { it.copy(aiBusy = "") }
                }
            } catch (e: Exception) {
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
        showMessage("AI 设置已保存")
    }

    suspend fun testConnection(settings: AiSettings, apiKey: String): String =
        withContext(Dispatchers.IO) { AiClient.test(settings, apiKey) }

    // ------------------------------------------------------------ import/export

    fun exportCurrentJson(): String {
        val rec = _state.value.current ?: return ""
        flushSave()
        return RecordEngine.exportRecordJson(rec.copy(updatedAt = RecordEngine.nowIso()))
    }

    fun exportCurrentText(): String {
        val s = _state.value
        val rec = s.current ?: return ""
        val tpl = templateFor(rec.templateId) ?: return ""
        return RecordEngine.formatText(rec, tpl, s.catalog)
    }

    fun exportBackupJson(): String {
        flushSave()
        return RecordEngine.exportBackupJson(_state.value.records)
    }

    fun importJson(text: String) {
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
                    "导入失败：${e.message ?: "文件格式不正确"}"
                }
            }
            showMessage(message)
        }
    }

    // ----------------------------------------------------------------- updates

    fun setUpdateChannel(channel: String) {
        val value = if (channel == "beta") "beta" else "stable"
        runCatching { store.saveUpdateChannel(value) }
        _state.update { it.copy(updateChannel = value) }
    }

    fun setAutoCheckUpdate(enabled: Boolean) {
        runCatching { store.saveAutoCheck(enabled) }
        _state.update { it.copy(autoCheckUpdate = enabled) }
    }

    fun checkForUpdate(manual: Boolean = true) {
        if (_state.value.updateChecking) return
        _state.update { it.copy(updateChecking = true) }
        viewModelScope.launch {
            try {
                val channel = _state.value.updateChannel
                val info = withContext(Dispatchers.IO) { UpdateClient.check(channel) }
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
                _state.update { it.copy(updateChecking = false) }
                if (manual) showMessage("检查更新失败：${e.message ?: "网络不可用"}")
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_state.value.updateBusy) return
        if (_state.value.updateInfo?.forceUpdate == true) return
        _state.update { it.copy(showUpdateDialog = false, updateError = "") }
    }

    fun startUpdate() {
        val s = _state.value
        val info = s.updateInfo ?: return
        val dl = info.download ?: return
        if (s.updateBusy || dl.url.isBlank()) return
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
                try {
                    UpdateClient.install(context, apk)
                    showMessage("已启动系统安装程序，请按提示完成更新")
                } catch (e: Exception) {
                    _state.update {
                        it.copy(
                            showUpdateDialog = true,
                            updateError = "无法启动安装程序：${e.message ?: "未知错误"}。请允许本应用「安装未知应用」后重试。",
                        )
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(updateBusy = false, updateError = e.message ?: "更新失败，请稍后重试", updatePercent = -1)
                }
            }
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
