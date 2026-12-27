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
data class CaseRecord(
    val id: String = "",
    val templateId: String = "",
    val templateName: String = "",
    val patient: PatientInfo = PatientInfo(),
    val values: Map<String, String> = emptyMap(),
    val checklist: Map<String, Boolean> = emptyMap(),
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
