package app.easycase.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
    explicitNulls = false
}

// ---------------------------------------------------------------------------
// Catalog (shared/catalog/catalog.json)
// ---------------------------------------------------------------------------

@Serializable
data class Catalog(
    val schemaVersion: Int = 1,
    val app: String = "",
    val updatedAt: String = "",
    val patientFields: PatientOptions = PatientOptions(),
    val hpiGuide: List<HpiGuideStep> = emptyList(),
    val aiPresets: List<AiPreset> = emptyList(),
    val templates: List<Template> = emptyList(),
)

@Serializable
data class PatientOptions(
    val genders: List<Option> = emptyList(),
    val ageUnits: List<Option> = emptyList(),
    val maritalStatuses: List<String> = emptyList(),
    val sources: List<String> = emptyList(),
    val reliabilities: List<String> = emptyList(),
)

@Serializable
data class Option(val code: String = "", val label: String = "")

@Serializable
data class HpiGuideStep(val key: String = "", val label: String = "", val placeholder: String = "")

@Serializable
data class AiPreset(
    val id: String = "",
    val name: String = "",
    val baseUrl: String = "",
    val model: String = "",
    val note: String = "",
)

@Serializable
data class Template(
    val id: String = "",
    val name: String = "",
    val shortName: String = "",
    val department: String = "",
    val accent: String = "#0F766E",
    val icon: String = "",
    val description: String = "",
    val suitableFor: String = "",
    val defaultGender: String? = null,
    val aiFocus: String = "",
    val chiefSuggestions: List<String> = emptyList(),
    val hpiSuggestions: List<String> = emptyList(),
    val checklist: List<ChecklistItem> = emptyList(),
    val redFlags: List<RedFlagRule> = emptyList(),
    val differentials: List<String> = emptyList(),
    val sections: List<SectionDef> = emptyList(),
)

@Serializable
data class ChecklistItem(
    val id: String = "",
    val group: String = "",
    val text: String = "",
    val priority: String = "normal",
    val appliesTo: String? = null,
)

@Serializable
data class RedFlagRule(
    val id: String = "",
    val keywords: List<String> = emptyList(),
    val message: String = "",
    val requires: List<String> = emptyList(),
)

@Serializable
data class SectionDef(
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val normalPreset: Boolean = false,
    val fields: List<FieldDef> = emptyList(),
)

@Serializable
data class FieldDef(
    val id: String = "",
    val label: String = "",
    val type: String = "text",
    val required: Boolean = false,
    val placeholder: String = "",
    val hint: String = "",
    val suggestions: List<String> = emptyList(),
    val normal: String? = null,
    val options: List<String> = emptyList(),
    val rows: Int? = null,
    val unit: String = "",
    val appliesTo: String? = null,
    val warnLow: Double? = null,
    val warnHigh: Double? = null,
    val formula: String = "",
)

// ---------------------------------------------------------------------------
// Case record
// ---------------------------------------------------------------------------

@Serializable
data class PatientInfo(
    val name: String = "",
    val gender: String = "",
    val age: String = "",
    val ageUnit: String = "year",
    val occupation: String = "",
    val ethnicity: String = "",
    val maritalStatus: String = "",
    val birthPlace: String = "",
    val address: String = "",
    val admissionDate: String = "",
    val recordDate: String = "",
    val source: String = "患者本人",
    val reliability: String = "可靠",
    val institution: String = "",
    val ward: String = "",
    val bedNo: String = "",
    val recorder: String = "",
)

@Serializable
data class ExamAttachment(
    val id: String = "",
    val name: String = "",
    val mime: String = "",
    val kind: String = "lab", // lab 实验室检查 | imaging 影像学检查
    val size: Long = 0,
    val createdAt: String = "",
    val storedName: String = "",
    val parsedText: String = "",
    val parsedEngine: String = "",
)

@Serializable
data class CaseRecord(
    val id: String = "",
    val templateId: String = "",
    val templateName: String = "",
    val patient: PatientInfo = PatientInfo(),
    val values: Map<String, String> = emptyMap(),
    val checklist: Map<String, Boolean> = emptyMap(),
    val attachments: List<ExamAttachment> = emptyList(),
    val status: String = "draft",
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Serializable
data class RecordEnvelope(
    val kind: String = "easycase.record",
    val schemaVersion: Int = 1,
    val exportedAt: String = "",
    val record: CaseRecord = CaseRecord(),
)

@Serializable
data class BackupEnvelope(
    val kind: String = "easycase.backup",
    val schemaVersion: Int = 1,
    val exportedAt: String = "",
    val records: List<CaseRecord> = emptyList(),
)

/** Deletion tombstone synced in cloud `deleted.json` so deleted records are not downloaded back. */
@Serializable
data class DeletedRecord(val id: String = "", val deletedAt: String = "")

@Serializable
data class DeletedEnvelope(
    val kind: String = "easycase.deleted",
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val deleted: List<DeletedRecord> = emptyList(),
)

@Serializable
data class AiSettings(
    val presetId: String = "deepseek",
    val baseUrl: String = "https://api.deepseek.com/v1",
    val model: String = "deepseek-chat",
    val temperature: Double = 0.2,
)

// ---------------------------------------------------------------------------
// Review / AI results
// ---------------------------------------------------------------------------

data class ReviewIssue(
    val severity: String = "warning", // critical | warning | info
    val fieldId: String = "",
    val sectionId: String = "",
    val title: String = "",
    val message: String = "",
    val suggestion: String = "",
)

data class AiPatch(
    val fieldId: String = "",
    val sectionTitle: String = "",
    val label: String = "",
    val value: String = "",
    val reason: String = "",
    val confidence: String = "medium",
)

data class AiReport(
    val source: String = "local", // local | ai
    val mode: String = "local",   // local | review | complete | polish
    val score: Int = 0,
    val summary: String = "",
    val issues: List<ReviewIssue> = emptyList(),
    val redFlags: List<String> = emptyList(),
    val differentials: List<String> = emptyList(),
    val questions: List<String> = emptyList(),
    val patches: List<AiPatch> = emptyList(),
)

data class ChatTurn(val role: String = "user", val content: String = "")

data class TemplateProgress(
    val requiredTotal: Int = 0,
    val requiredDone: Int = 0,
    val highTotal: Int = 0,
    val highDone: Int = 0,
    val checklistTotal: Int = 0,
    val checklistDone: Int = 0,
    val sectionDone: Map<String, Int> = emptyMap(),   // sectionId -> filled applicable required fields
    val sectionTotal: Map<String, Int> = emptyMap(),
) {
    val requiredRatio: Float get() = if (requiredTotal == 0) 1f else requiredDone.toFloat() / requiredTotal
    val percent: Int get() = (requiredRatio * 100).toInt().coerceIn(0, 100)
    val checklistPercent: Int
        get() = if (highTotal == 0) 100 else (highDone * 100 / highTotal).coerceIn(0, 100)
}

// ---------------------------------------------------------------------------
// Terms of use (shared/legal/terms.json)
// ---------------------------------------------------------------------------

@Serializable
data class TermsSection(val heading: String = "", val paragraphs: List<String> = emptyList())

@Serializable
data class TermsDoc(
    val version: String = "",
    val title: String = "",
    val updatedAt: String = "",
    val effectiveDate: String = "",
    val intro: String = "",
    val notice: String = "",
    val sections: List<TermsSection> = emptyList(),
    val footer: String = "",
)

// ---------------------------------------------------------------------------
// Sync (WebDAV / S3-compatible)
// ---------------------------------------------------------------------------

@Serializable
data class SyncConfig(
    val provider: String = "none", // none | webdav | s3
    val webdavUrl: String = "",
    val webdavUsername: String = "",
    val remoteDir: String = "easycase-sync",
    val s3Endpoint: String = "s3.bitiful.net",
    val s3Region: String = "cn-east-1",
    val s3Bucket: String = "",
    val s3Prefix: String = "easycase-sync",
    val s3PathStyle: Boolean = false,
    val syncRecords: Boolean = true,
    val syncSettings: Boolean = false,
    val syncApiKeys: Boolean = false,
    val syncAiUsage: Boolean = true,
    val autoSync: Boolean = false,
)

@Serializable
data class SyncSecrets(
    val webdavPassword: String = "",
    val s3AccessKey: String = "",
    val s3SecretKey: String = "",
)

/** Settings that may travel between devices. API keys are only carried when the user enables API Key sync. */
@Serializable
data class SyncableSettings(
    val themeMode: String = "system",
    val themeColor: String = "teal",
    val aiPresetId: String = "deepseek",
    val aiBaseUrl: String = "https://api.deepseek.com/v1",
    val aiModel: String = "deepseek-chat",
    val aiTemperature: Double = 0.2,
    val updateChannel: String = "stable",
    val autoCheckUpdate: Boolean = true,
    val aiApiKey: String = "",
    val ocrApiKey: String = "",
    val voiceApiKey: String = "",
    val apiKeysIncluded: Boolean = false,
)

@Serializable
data class SyncSettingsDoc(
    val kind: String = "easycase.sync.settings",
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val settings: SyncableSettings = SyncableSettings(),
)

data class SyncOutcome(
    val ok: Boolean = true,
    val message: String = "",
    val pulledNew: Int = 0,
    val pulledUpdated: Int = 0,
    val pushedNew: Int = 0,
    val pushedUpdated: Int = 0,
    val deletedApplied: Int = 0,
    val remoteDeletedRemoved: Int = 0,
    val settingsAction: String = "", // 上传 | 下载 | 一致 | 跳过
)

// ---------------------------------------------------------------------------
// AI guided HPI consultation (智能问诊)
// ---------------------------------------------------------------------------

@Serializable
data class ConsultEntry(val question: String = "", val answer: String = "", val topic: String = "")

@Serializable
data class ConsultOption(
    val label: String = "",
    val hint: String = "",
    val placeholder: String = "",
    val inputType: String = "text", // text | number | decimal | textarea
    val unit: String = "",
)

@Serializable
data class ConsultStep(
    val stage: String = "",
    val question: String = "",
    val options: List<ConsultOption> = emptyList(),
    val finished: Boolean = false,
    val summary: String = "",
    val draft: String = "",
    val drafts: Map<String, String> = emptyMap(),
    val plainText: String = "",
)

/** Structured multi-section consultation drafts keyed by field id (e.g. hpi.story / past.allergy / cardio.symptoms). */
@Serializable
data class ConsultDrafts(val fields: Map<String, String> = emptyMap())

/** Configuration of an optional online helper (visual OCR or speech-to-text); credentials stay encrypted on device. */
@Serializable
data class ToolSettings(
    val presetId: String = "",
    val baseUrl: String = "",
    val model: String = "",
    val promptMode: String = "auto", // auto | free | markdown (DeepSeek-OCR official prompts)
)

/** Reusable provider configuration (AI assistant / online OCR / voice transcription). API keys are stored encrypted separately. */
@Serializable
data class ProviderProfile(
    val id: String = "",
    val name: String = "",
    val presetId: String = "",
    val baseUrl: String = "",
    val model: String = "",
    val temperature: Double = 0.2,
    val promptMode: String = "auto",
    val updatedAt: String = "",
)
