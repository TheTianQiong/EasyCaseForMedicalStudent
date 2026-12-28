namespace EasyCase.Core;

// ---------------------------------------------------------------------------
// Catalog (shared/catalog/catalog.json)
// ---------------------------------------------------------------------------

public sealed class Catalog
{
    public int SchemaVersion { get; set; } = 1;
    public string App { get; set; } = "";
    public string UpdatedAt { get; set; } = "";
    public PatientOptions PatientFields { get; set; } = new();
    public List<HpiGuideStep> HpiGuide { get; set; } = new();
    public List<AiPreset> AiPresets { get; set; } = new();
    public List<Template> Templates { get; set; } = new();
}

public sealed class PatientOptions
{
    public List<OptionItem> Genders { get; set; } = new();
    public List<OptionItem> AgeUnits { get; set; } = new();
    public List<string> MaritalStatuses { get; set; } = new();
    public List<string> Sources { get; set; } = new();
    public List<string> Reliabilities { get; set; } = new();
}

public sealed class OptionItem
{
    public string Code { get; set; } = "";
    public string Label { get; set; } = "";
}

public sealed class HpiGuideStep
{
    public string Key { get; set; } = "";
    public string Label { get; set; } = "";
    public string Placeholder { get; set; } = "";
}

public sealed class AiPreset
{
    public string Id { get; set; } = "";
    public string Name { get; set; } = "";
    public string BaseUrl { get; set; } = "";
    public string Model { get; set; } = "";
    public string Note { get; set; } = "";
}

public sealed class Template
{
    public string Id { get; set; } = "";
    public string Name { get; set; } = "";
    public string ShortName { get; set; } = "";
    public string Department { get; set; } = "";
    public string Accent { get; set; } = "#0F766E";
    public string Icon { get; set; } = "";
    public string Description { get; set; } = "";
    public string SuitableFor { get; set; } = "";
    public string? DefaultGender { get; set; }
    public string AiFocus { get; set; } = "";
    public List<string> ChiefSuggestions { get; set; } = new();
    public List<string> HpiSuggestions { get; set; } = new();
    public List<ChecklistItem> Checklist { get; set; } = new();
    public List<RedFlagRule> RedFlags { get; set; } = new();
    public List<string> Differentials { get; set; } = new();
    public List<SectionDef> Sections { get; set; } = new();
}

public sealed class ChecklistItem
{
    public string Id { get; set; } = "";
    public string Group { get; set; } = "";
    public string Text { get; set; } = "";
    public string Priority { get; set; } = "normal";
    public string? AppliesTo { get; set; }
}

public sealed class RedFlagRule
{
    public string Id { get; set; } = "";
    public List<string> Keywords { get; set; } = new();
    public string Message { get; set; } = "";
    public List<string> Requires { get; set; } = new();
}

public sealed class SectionDef
{
    public string Id { get; set; } = "";
    public string Title { get; set; } = "";
    public string Subtitle { get; set; } = "";
    public bool NormalPreset { get; set; }
    public List<FieldDef> Fields { get; set; } = new();
}

public sealed class FieldDef
{
    public string Id { get; set; } = "";
    public string Label { get; set; } = "";
    public string Type { get; set; } = "text";
    public bool Required { get; set; }
    public string Placeholder { get; set; } = "";
    public string Hint { get; set; } = "";
    public List<string> Suggestions { get; set; } = new();
    public string? Normal { get; set; }
    public List<string> Options { get; set; } = new();
    public int? Rows { get; set; }
    public string Unit { get; set; } = "";
    public string? AppliesTo { get; set; }
    public double? WarnLow { get; set; }
    public double? WarnHigh { get; set; }
    public string Formula { get; set; } = "";
}

// ---------------------------------------------------------------------------
// Case record
// ---------------------------------------------------------------------------

public sealed class PatientInfo
{
    public string Name { get; set; } = "";
    public string Gender { get; set; } = "";
    public string Age { get; set; } = "";
    public string AgeUnit { get; set; } = "year";
    public string Occupation { get; set; } = "";
    public string Ethnicity { get; set; } = "";
    public string MaritalStatus { get; set; } = "";
    public string BirthPlace { get; set; } = "";
    public string Address { get; set; } = "";
    public string AdmissionDate { get; set; } = "";
    public string RecordDate { get; set; } = "";
    public string Source { get; set; } = "患者本人";
    public string Reliability { get; set; } = "可靠";
    public string Institution { get; set; } = "";
    public string Ward { get; set; } = "";
    public string BedNo { get; set; } = "";
    public string Recorder { get; set; } = "";
}

public sealed class CaseRecord
{
    public string Id { get; set; } = "";
    public string TemplateId { get; set; } = "";
    public string TemplateName { get; set; } = "";
    public PatientInfo Patient { get; set; } = new();
    public Dictionary<string, string> Values { get; set; } = new();
    public Dictionary<string, bool> Checklist { get; set; } = new();
    public string Status { get; set; } = "draft";
    public string CreatedAt { get; set; } = "";
    public string UpdatedAt { get; set; } = "";
}

public sealed class RecordEnvelope
{
    public string Kind { get; set; } = "easycase.record";
    public int SchemaVersion { get; set; } = 1;
    public string ExportedAt { get; set; } = "";
    public CaseRecord Record { get; set; } = new();
}

public sealed class BackupEnvelope
{
    public string Kind { get; set; } = "easycase.backup";
    public int SchemaVersion { get; set; } = 1;
    public string ExportedAt { get; set; } = "";
    public List<CaseRecord> Records { get; set; } = new();
}

/// <summary>Deletion tombstone synced in cloud deleted.json so deleted records are not downloaded back.</summary>
public sealed class DeletedRecord
{
    public string Id { get; set; } = "";
    public string DeletedAt { get; set; } = "";
}

public sealed class DeletedEnvelope
{
    public string Kind { get; set; } = "easycase.deleted";
    public int SchemaVersion { get; set; } = 1;
    public string UpdatedAt { get; set; } = "";
    public List<DeletedRecord> Deleted { get; set; } = new();
}

public sealed class AppSettings
{
    public string PresetId { get; set; } = "deepseek";
    public string BaseUrl { get; set; } = "https://api.deepseek.com/v1";
    public string Model { get; set; } = "deepseek-chat";
    public double Temperature { get; set; } = 0.2;
    public string Theme { get; set; } = "system"; // system | light | dark
    public string ThemeColor { get; set; } = "teal"; // theme preset id or "system"
    public string UpdateChannel { get; set; } = "stable"; // stable | beta
    public bool AutoCheckUpdate { get; set; } = true;
    public string SyncSettingsUpdatedAt { get; set; } = "";
    public string TermsAcceptedVersion { get; set; } = "";
    public string LastSyncAt { get; set; } = "";
    // Online OCR (handwriting) and voice input (keys stored separately, never synced)
    public string OcrPresetId { get; set; } = "bailian-ocr";
    public string OcrBaseUrl { get; set; } = "https://dashscope.aliyuncs.com/compatible-mode/v1";
    public string OcrModel { get; set; } = "qwen-vl-ocr-latest";
    public string VoicePresetId { get; set; } = "system"; // system | siliconflow | custom
    public string VoiceBaseUrl { get; set; } = "https://api.siliconflow.cn/v1";
    public string VoiceModel { get; set; } = "FunAudioLLM/SenseVoiceSmall";
}

// ---------------------------------------------------------------------------
// Terms of use (shared/legal/terms.json)
// ---------------------------------------------------------------------------

public sealed class TermsSection
{
    public string Heading { get; set; } = "";
    public List<string> Paragraphs { get; set; } = new();
}

public sealed class TermsDoc
{
    public string Version { get; set; } = "";
    public string Title { get; set; } = "";
    public string UpdatedAt { get; set; } = "";
    public string EffectiveDate { get; set; } = "";
    public string Intro { get; set; } = "";
    public string Notice { get; set; } = "";
    public List<TermsSection> Sections { get; set; } = new();
    public string Footer { get; set; } = "";
}

// ---------------------------------------------------------------------------
// Sync (WebDAV / S3-compatible)
// ---------------------------------------------------------------------------

public sealed class SyncConfig
{
    public string Provider { get; set; } = "none"; // none | webdav | s3
    public string WebdavUrl { get; set; } = "";
    public string WebdavUsername { get; set; } = "";
    public string RemoteDir { get; set; } = "easycase-sync";
    public string S3Endpoint { get; set; } = "s3.bitiful.net";
    public string S3Region { get; set; } = "cn-east-1";
    public string S3Bucket { get; set; } = "";
    public string S3Prefix { get; set; } = "easycase-sync";
    public bool S3PathStyle { get; set; }
    public bool SyncRecords { get; set; } = true;
    public bool SyncSettings { get; set; }
    public bool SyncApiKeys { get; set; }
    public bool SyncAiUsage { get; set; } = true;
    public bool AutoSync { get; set; }
}

public sealed class SyncSecrets
{
    public string WebdavPassword { get; set; } = "";
    public string S3AccessKey { get; set; } = "";
    public string S3SecretKey { get; set; } = "";
}

public sealed class SyncableSettings
{
    public string ThemeMode { get; set; } = "system";
    public string ThemeColor { get; set; } = "teal";
    public string AiPresetId { get; set; } = "deepseek";
    public string AiBaseUrl { get; set; } = "https://api.deepseek.com/v1";
    public string AiModel { get; set; } = "deepseek-chat";
    public double AiTemperature { get; set; } = 0.2;
    public string UpdateChannel { get; set; } = "stable";
    public bool AutoCheckUpdate { get; set; } = true;
    public string AiApiKey { get; set; } = "";
    public string OcrApiKey { get; set; } = "";
    public string VoiceApiKey { get; set; } = "";
    public bool ApiKeysIncluded { get; set; }
}

public sealed class SyncSettingsDoc
{
    public string Kind { get; set; } = "easycase.sync.settings";
    public int SchemaVersion { get; set; } = 1;
    public string UpdatedAt { get; set; } = "";
    public SyncableSettings Settings { get; set; } = new();
}

public sealed class SyncRunResult
{
    public bool Ok { get; set; } = true;
    public string Message { get; set; } = "";
    public int PulledNew { get; set; }
    public int PulledUpdated { get; set; }
    public int PushedNew { get; set; }
    public int PushedUpdated { get; set; }
    public int DeletedApplied { get; set; }
    public int RemoteDeletedRemoved { get; set; }
    public bool TombstonesChanged { get; set; }
    public string SettingsAction { get; set; } = "";
    public List<CaseRecord>? MergedRecords { get; set; }
    public List<DeletedRecord>? MergedDeleted { get; set; }
    public SyncableSettings? AppliedSettings { get; set; }
    public string AppliedSettingsUpdatedAt { get; set; } = "";
    public AiUsageDoc? MergedAiUsage { get; set; }
}

// ---------------------------------------------------------------------------
// AI guided HPI consultation (智能问诊)
// ---------------------------------------------------------------------------

public sealed class ConsultEntry
{
    public string Question { get; set; } = "";
    public string Answer { get; set; } = "";
    public string Topic { get; set; } = "";
}

public sealed class ConsultOption
{
    public string Label { get; set; } = "";
    public string Hint { get; set; } = "";
    public string Placeholder { get; set; } = "";
    public string InputType { get; set; } = "text"; // text | number | decimal | textarea
    public string Unit { get; set; } = "";
}

public sealed class ConsultStep
{
    public string Stage { get; set; } = "";
    public string Question { get; set; } = "";
    public List<ConsultOption> Options { get; set; } = new();
    public bool Finished { get; set; }
    public string Summary { get; set; } = "";
    public string Draft { get; set; } = "";
    public Dictionary<string, string> Drafts { get; set; } = new();
    public string PlainText { get; set; } = "";
}

/// <summary>Structured multi-section consultation drafts keyed by field id (e.g. hpi.story / past.allergy / cardio.symptoms).</summary>
public sealed class ConsultDrafts
{
    public Dictionary<string, string> Fields { get; set; } = new();
}

// ---------------------------------------------------------------------------
// Review / AI results
// ---------------------------------------------------------------------------

public sealed class ReviewIssue
{
    public string Severity { get; set; } = "warning"; // critical | warning | info
    public string FieldId { get; set; } = "";
    public string SectionId { get; set; } = "";
    public string Title { get; set; } = "";
    public string Message { get; set; } = "";
    public string Suggestion { get; set; } = "";
}

public sealed class AiPatch
{
    public string FieldId { get; set; } = "";
    public string SectionTitle { get; set; } = "";
    public string Label { get; set; } = "";
    public string Value { get; set; } = "";
    public string Reason { get; set; } = "";
    public string Confidence { get; set; } = "medium";
}

public sealed class AiReport
{
    public string Source { get; set; } = "local";
    public string Mode { get; set; } = "local";
    public int Score { get; set; }
    public string Summary { get; set; } = "";
    public List<ReviewIssue> Issues { get; set; } = new();
    public List<string> RedFlags { get; set; } = new();
    public List<string> Differentials { get; set; } = new();
    public List<string> Questions { get; set; } = new();
    public List<AiPatch> Patches { get; set; } = new();
}

public sealed class ChatTurn
{
    public string Role { get; set; } = "user";
    public string Content { get; set; } = "";
    public ChatTurn() { }
    public ChatTurn(string role, string content) { Role = role; Content = content; }
}

public sealed class TemplateProgress
{
    public int RequiredTotal { get; set; }
    public int RequiredDone { get; set; }
    public int HighTotal { get; set; }
    public int HighDone { get; set; }
    public int ChecklistTotal { get; set; }
    public int ChecklistDone { get; set; }
    public Dictionary<string, int> SectionDone { get; set; } = new();
    public Dictionary<string, int> SectionTotal { get; set; } = new();

    public double RequiredRatio => RequiredTotal == 0 ? 1.0 : (double)RequiredDone / RequiredTotal;
    public int Percent => (int)Math.Clamp(Math.Floor(RequiredRatio * 100), 0, 100);
    public int ChecklistPercent => HighTotal == 0 ? 100 : Math.Clamp(HighDone * 100 / HighTotal, 0, 100);
}

public sealed class ImportResult
{
    public int Added { get; set; }
    public int Updated { get; set; }
    public int Skipped { get; set; }
    public int Invalid { get; set; }
    public int Parsed { get; set; }
    public string Message { get; set; } = "";
}
