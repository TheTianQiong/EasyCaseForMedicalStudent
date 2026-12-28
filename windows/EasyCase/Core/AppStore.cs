using Microsoft.UI.Dispatching;

namespace EasyCase.Core;

/// <summary>
/// Local store: shared catalog, case records, settings and the DPAPI-protected API key.
/// Everything lives under %LOCALAPPDATA%\EasyCase and never leaves the machine unless exported.
/// </summary>
public sealed class AppStore
{
    public string DataDir { get; }
    public Catalog Catalog { get; private set; } = new();
    public List<CaseRecord> Records { get; private set; } = new();
    public List<DeletedRecord> DeletedRecords { get; private set; } = new();
    public AiUsageDoc AiStatistics { get; private set; } = new();
    public CaseRecord? Current { get; private set; }
    public AppSettings Settings { get; private set; } = new();
    public string ApiKey { get; private set; } = "";
    public TermsDoc Terms { get; private set; } = new();
    public SyncConfig Sync { get; private set; } = new();
    public SyncSecrets SyncCreds { get; private set; } = new();
    public string OcrApiKey { get; private set; } = "";
    public string VoiceApiKey { get; private set; } = "";

    private readonly string _casesFile;
    private readonly string _settingsFile;
    private readonly string _secretFile;
    private readonly string _syncFile;
    private readonly string _syncSecretFile;
    private readonly string _ocrSecretFile;
    private readonly string _voiceSecretFile;
    private readonly string _customModulesFile;
    private readonly string _deletedFile;
    private readonly string _aiUsageFile;
    private readonly string _aiDeviceFile;
    private Catalog _baseCatalog = new();
    private Dictionary<string, List<SectionDef>> _customTemplateModules = new();
    private readonly DispatcherQueueTimer? _saveTimer;

    public IReadOnlyList<SectionDef> CustomModulesFor(string templateId) =>
        _customTemplateModules.TryGetValue(templateId, out var list) && list is not null
            ? list.Where(s => s is not null && s.Id.StartsWith(CustomModules.Prefix, StringComparison.Ordinal)).ToList()
            : Array.Empty<SectionDef>();

    /// <summary>Local override of one built-in template section (null = built-in default).</summary>
    public SectionDef? SectionTemplateFor(string templateId, string sectionId)
    {
        if (!_customTemplateModules.TryGetValue(templateId, out var list) || list is null) return null;
        var oid = CustomModules.OverrideId(sectionId);
        var raw = list.FirstOrDefault(s => s is not null && s.Id == oid);
        if (raw is null) return null;
        var original = _baseCatalog.Templates.FirstOrDefault(t => t.Id == templateId)?.Sections.FirstOrDefault(s => s.Id == sectionId);
        return CustomModules.NormalizeOverride(sectionId, raw, original);
    }

    public bool SaveSectionTemplate(string templateId, string sectionId, SectionDef section)
    {
        if (string.IsNullOrWhiteSpace(templateId) || string.IsNullOrWhiteSpace(sectionId)) return false;
        var original = _baseCatalog.Templates.FirstOrDefault(t => t.Id == templateId)?.Sections.FirstOrDefault(s => s.Id == sectionId);
        var norm = CustomModules.NormalizeOverride(sectionId, section, original);
        if (norm is null) return false;
        if (!_customTemplateModules.TryGetValue(templateId, out var list) || list is null)
        {
            list = new List<SectionDef>();
            _customTemplateModules[templateId] = list;
        }
        var oid = CustomModules.OverrideId(sectionId);
        list.RemoveAll(s => s is not null && s.Id == oid);
        list.Add(norm);
        SaveCustomModulesFile();
        RebuildCatalog();
        AppLog.Action("section_template_save", $"template={templateId} section={sectionId} fields={norm.Fields.Count}");
        return true;
    }

    public void ResetSectionTemplate(string templateId, string sectionId)
    {
        if (!_customTemplateModules.TryGetValue(templateId, out var list) || list is null) return;
        var oid = CustomModules.OverrideId(sectionId);
        if (list.RemoveAll(s => s is not null && s.Id == oid) > 0)
        {
            if (list.Count == 0) _customTemplateModules.Remove(templateId);
            SaveCustomModulesFile();
            RebuildCatalog();
            AppLog.Action("section_template_reset", $"template={templateId} section={sectionId}");
        }
    }

    /// <summary>Backward-compatible PE helpers.</summary>
    public SectionDef? PeTemplateFor(string templateId) => SectionTemplateFor(templateId, CustomModules.PeSectionId);

    public bool SavePeTemplate(string templateId, SectionDef section) =>
        SaveSectionTemplate(templateId, CustomModules.PeSectionId, section);

    public void ResetPeTemplate(string templateId) => ResetSectionTemplate(templateId, CustomModules.PeSectionId);

    public AppStore()
    {
        DataDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "EasyCase");
        Directory.CreateDirectory(DataDir);
        _casesFile = Path.Combine(DataDir, "cases.json");
        _settingsFile = Path.Combine(DataDir, "settings.json");
        _secretFile = Path.Combine(DataDir, "secrets.dat");
        _syncFile = Path.Combine(DataDir, "sync.json");
        _syncSecretFile = Path.Combine(DataDir, "sync-secrets.dat");
        _ocrSecretFile = Path.Combine(DataDir, "ocr-secret.dat");
        _voiceSecretFile = Path.Combine(DataDir, "voice-secret.dat");
        _customModulesFile = Path.Combine(DataDir, "custom-modules.json");
        _deletedFile = Path.Combine(DataDir, "deleted-records.json");
        _aiUsageFile = Path.Combine(DataDir, "ai-usage.json");
        _aiDeviceFile = Path.Combine(DataDir, "ai-device.id");

        try
        {
            var queue = DispatcherQueue.GetForCurrentThread();
            if (queue is not null)
            {
                _saveTimer = queue.CreateTimer();
                _saveTimer.Interval = TimeSpan.FromMilliseconds(450);
                _saveTimer.IsRepeating = false;
                _saveTimer.Tick += (_, _) => SaveRecordsNow();
            }
        }
        catch
        {
            _saveTimer = null;
        }

        LoadCatalog();
        LoadTerms();
        LoadCases();
        LoadDeleted();
        LoadAiUsage();
        LoadSettings();
        LoadSync();
        AppLog.Info(
            "App",
            $"init catalogTemplates={Catalog.Templates.Count} records={Records.Count} themeMode={Settings.Theme} themeColor={Settings.ThemeColor} " +
            $"aiModel={Settings.Model} aiKeyConfigured={!string.IsNullOrWhiteSpace(ApiKey)} ocrPreset={Settings.OcrPresetId} ocrKeyConfigured={!string.IsNullOrWhiteSpace(OcrApiKey)} " +
            $"voicePreset={Settings.VoicePresetId} voiceKeyConfigured={!string.IsNullOrWhiteSpace(VoiceApiKey)} termsVersion={Terms.Version} " +
            $"termsAccepted={Settings.TermsAcceptedVersion == Terms.Version} syncProvider={Sync.Provider} syncRecords={Sync.SyncRecords} syncSettings={Sync.SyncSettings} syncAiUsage={Sync.SyncAiUsage} syncAuto={Sync.AutoSync} " +
            $"updateChannel={Settings.UpdateChannel} autoCheckUpdate={Settings.AutoCheckUpdate} lastSyncAt={Settings.LastSyncAt}");
        AppLog.Action("app_start", $"records={Records.Count} termsAccepted={Settings.TermsAcceptedVersion == Terms.Version}");
    }

    // ------------------------------------------------------------------ loading

    private void LoadCatalog()
    {
        var candidates = new[]
        {
            Path.Combine(AppContext.BaseDirectory, "Assets", "catalog.json"),
            Path.Combine(AppContext.BaseDirectory, "catalog.json"),
        };
        var path = candidates.FirstOrDefault(File.Exists)
                   ?? throw new FileNotFoundException("未找到模板库 Assets/catalog.json，请重新安装或重新构建应用。");
        _baseCatalog = AppJson.Deserialize<Catalog>(File.ReadAllText(path))
                  ?? throw new InvalidDataException("模板库 catalog.json 解析失败。");
        LoadCustomModules();
        RebuildCatalog();
    }

    private void LoadCustomModules()
    {
        _customTemplateModules = new Dictionary<string, List<SectionDef>>();
        if (!File.Exists(_customModulesFile)) return;
        try
        {
            _customTemplateModules = AppJson.Deserialize<Dictionary<string, List<SectionDef>>>(File.ReadAllText(_customModulesFile))
                                    ?? new Dictionary<string, List<SectionDef>>();
        }
        catch
        {
            _customTemplateModules = new Dictionary<string, List<SectionDef>>();
        }
    }

    private void SaveCustomModulesFile()
    {
        try { File.WriteAllText(_customModulesFile, AppJson.Serialize(_customTemplateModules)); }
        catch { }
    }

    private void RebuildCatalog()
    {
        Catalog = CustomModules.Merge(_baseCatalog, _customTemplateModules);
    }

    public void SaveCustomModule(string templateId, SectionDef section)
    {
        if (string.IsNullOrWhiteSpace(templateId)) return;
        var fallback = "m" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds().ToString("x");
        var norm = CustomModules.Normalize(section, fallback);
        if (norm is null) return;
        if (!_customTemplateModules.TryGetValue(templateId, out var list) || list is null)
        {
            list = new List<SectionDef>();
            _customTemplateModules[templateId] = list;
        }
        list.RemoveAll(s => s is not null && s.Id == norm.Id);
        list.Add(norm);
        SaveCustomModulesFile();
        RebuildCatalog();
        AppLog.Action("custom_module_save", $"template={templateId} section={norm.Id} fields={norm.Fields.Count}");
    }

    public void DeleteCustomModule(string templateId, string sectionId)
    {
        if (!_customTemplateModules.TryGetValue(templateId, out var list) || list is null) return;
        if (sectionId.StartsWith(CustomModules.Prefix, StringComparison.Ordinal) && list.RemoveAll(s => s is not null && s.Id == sectionId) > 0)
        {
            if (list.Count == 0) _customTemplateModules.Remove(templateId);
            SaveCustomModulesFile();
            RebuildCatalog();
            AppLog.Action("custom_module_delete", $"template={templateId} section={sectionId}");
        }
    }

    private void LoadTerms()
    {
        var candidates = new[]
        {
            Path.Combine(AppContext.BaseDirectory, "Assets", "terms.json"),
            Path.Combine(AppContext.BaseDirectory, "terms.json"),
        };
        var path = candidates.FirstOrDefault(File.Exists);
        if (path is null) return;
        try { Terms = AppJson.Deserialize<TermsDoc>(File.ReadAllText(path)) ?? new TermsDoc(); }
        catch { Terms = new TermsDoc(); }
    }

    private void LoadCases()
    {
        if (!File.Exists(_casesFile)) return;
        try
        {
            var list = AppJson.Deserialize<List<CaseRecord>>(File.ReadAllText(_casesFile)) ?? new List<CaseRecord>();
            Records = list.Where(r => r is not null).Select(NormalizeStored).ToList();
        }
        catch
        {
            try { File.Copy(_casesFile, Path.Combine(DataDir, $"cases.corrupt-{DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()}.json"), true); } catch { }
            Records = new List<CaseRecord>();
        }
    }

    private void LoadDeleted()
    {
        if (!File.Exists(_deletedFile)) return;
        try
        {
            DeletedRecords = AppJson.Deserialize<List<DeletedRecord>>(File.ReadAllText(_deletedFile)) ?? new List<DeletedRecord>();
        }
        catch
        {
            DeletedRecords = new List<DeletedRecord>();
        }
    }

    private void SaveDeleted()
    {
        try { File.WriteAllText(_deletedFile, AppJson.Serialize(DeletedRecords)); }
        catch (Exception e) { AppLog.Error("Store", "save deleted tombstones failed", e); }
    }

    private string LoadOrCreateAiDeviceId()
    {
        try
        {
            if (File.Exists(_aiDeviceFile))
            {
                var existing = File.ReadAllText(_aiDeviceFile).Trim();
                if (existing.Length > 0) return existing;
            }
            var id = Guid.NewGuid().ToString("N");
            File.WriteAllText(_aiDeviceFile, id);
            return id;
        }
        catch (Exception e)
        {
            AppLog.Error("Store", "create AI device id failed", e);
            return "local";
        }
    }

    private void LoadAiUsage()
    {
        var doc = new AiUsageDoc();
        if (File.Exists(_aiUsageFile))
        {
            try { doc = AppJson.Deserialize<AiUsageDoc>(File.ReadAllText(_aiUsageFile)) ?? new AiUsageDoc(); }
            catch { doc = new AiUsageDoc(); }
        }
        var machine = (Environment.MachineName ?? "").Trim();
        AiStatistics = EasyCase.Core.AiUsage.EnsureDevice(
            doc, LoadOrCreateAiDeviceId(), machine.Length > 0 ? machine : "Windows 设备", "windows", RecordEngine.NowIso());
        SaveAiUsage();
    }

    /// <summary>Replaces the in-memory AI usage doc (local + synced peer snapshots) and persists it.</summary>
    public void ReplaceAiUsage(AiUsageDoc doc)
    {
        var machine = (Environment.MachineName ?? "").Trim();
        AiStatistics = EasyCase.Core.AiUsage.EnsureDevice(
            doc ?? new AiUsageDoc(), LoadOrCreateAiDeviceId(), machine.Length > 0 ? machine : "Windows 设备", "windows", RecordEngine.NowIso());
        SaveAiUsage();
    }

    private void SaveAiUsage()
    {
        try { File.WriteAllText(_aiUsageFile, AppJson.Serialize(AiStatistics)); }
        catch (Exception e) { AppLog.Error("Store", "save AI usage stats failed", e); }
    }

    public void RecordAiUsage(string mode, string templateName = "", int inputChars = 0, int outputChars = 0,
        bool success = true, long durationMs = 0, int suggestions = 0)
    {
        AiStatistics = EasyCase.Core.AiUsage.Record(AiStatistics, mode, templateName, inputChars, outputChars, success, durationMs, suggestions);
        SaveAiUsage();
    }

    public void RecordAiApplied(int count)
    {
        if (count <= 0) return;
        AiStatistics = EasyCase.Core.AiUsage.RecordApplied(AiStatistics, count);
        SaveAiUsage();
    }

    public void ReplaceDeleted(List<DeletedRecord> records)
    {
        DeletedRecords = (records ?? new List<DeletedRecord>())
            .Where(d => d is not null && !string.IsNullOrWhiteSpace(d.Id))
            .OrderByDescending(d => d.DeletedAt, StringComparer.Ordinal)
            .ToList();
        SaveDeleted();
    }

    private static CaseRecord NormalizeStored(CaseRecord rec)
    {
        rec.Patient ??= new PatientInfo();
        rec.Values ??= new Dictionary<string, string>();
        rec.Checklist ??= new Dictionary<string, bool>();
        if (string.IsNullOrWhiteSpace(rec.Patient.AgeUnit)) rec.Patient.AgeUnit = "year";
        return rec;
    }

    private void LoadSettings()
    {
        try
        {
            if (File.Exists(_settingsFile))
                Settings = AppJson.Deserialize<AppSettings>(File.ReadAllText(_settingsFile)) ?? new AppSettings();
        }
        catch { Settings = new AppSettings(); }
        if (string.IsNullOrWhiteSpace(Settings.ThemeColor)) Settings.ThemeColor = "teal";
        try
        {
            if (File.Exists(_secretFile)) ApiKey = SecretProtector.UnprotectString(File.ReadAllText(_secretFile));
        }
        catch { ApiKey = ""; }
        try
        {
            if (File.Exists(_ocrSecretFile)) OcrApiKey = SecretProtector.UnprotectString(File.ReadAllText(_ocrSecretFile));
        }
        catch { OcrApiKey = ""; }
        try
        {
            if (File.Exists(_voiceSecretFile)) VoiceApiKey = SecretProtector.UnprotectString(File.ReadAllText(_voiceSecretFile));
        }
        catch { VoiceApiKey = ""; }
    }

    private void LoadSync()
    {
        try
        {
            if (File.Exists(_syncFile))
                Sync = AppJson.Deserialize<SyncConfig>(File.ReadAllText(_syncFile)) ?? new SyncConfig();
        }
        catch { Sync = new SyncConfig(); }
        try
        {
            if (File.Exists(_syncSecretFile))
            {
                var plain = SecretProtector.UnprotectString(File.ReadAllText(_syncSecretFile));
                if (!string.IsNullOrWhiteSpace(plain))
                    SyncCreds = AppJson.Deserialize<SyncSecrets>(plain) ?? new SyncSecrets();
            }
        }
        catch { SyncCreds = new SyncSecrets(); }
    }

    private void SaveSettingsFile()
    {
        try { File.WriteAllText(_settingsFile, AppJson.Serialize(Settings)); }
        catch { /* keep in-memory settings even if disk is unavailable */ }
    }

    // ------------------------------------------------------------------ saving

    public void ScheduleSave()
    {
        if (_saveTimer is null)
        {
            SaveRecordsNow();
            return;
        }
        _saveTimer.Stop();
        _saveTimer.Start();
    }

    public void Flush()
    {
        _saveTimer?.Stop();
        SaveRecordsNow();
    }

    public void SaveRecordsNow()
    {
        try
        {
            var json = AppJson.Serialize(Records);
            var temp = _casesFile + ".tmp";
            File.WriteAllText(temp, json);
            File.Move(temp, _casesFile, true);
            AppLog.Debug("Store", $"cases saved count={Records.Count} bytes={json.Length}");
        }
        catch (Exception e)
        {
            // Keep the app usable even if the disk is temporarily unavailable.
            AppLog.Error("Store", $"save cases failed count={Records.Count}", e);
        }
    }

    // ------------------------------------------------------------------ cases

    public Template? TemplateFor(string templateId) => Catalog.Templates.FirstOrDefault(t => t.Id == templateId);

    public CaseRecord CreateRecord(string templateId)
    {
        Flush();
        var tpl = TemplateFor(templateId) ?? throw new InvalidOperationException("未找到模板：" + templateId);
        var now = RecordEngine.NowIso();
        var today = RecordEngine.TodayYmd();
        var record = new CaseRecord
        {
            Id = RecordEngine.NewId(),
            TemplateId = tpl.Id,
            TemplateName = tpl.Name,
            Patient = new PatientInfo
            {
                Gender = tpl.DefaultGender ?? "",
                AgeUnit = tpl.Id == "pediatrics" ? "month" : "year",
                AdmissionDate = today,
                RecordDate = today,
                Source = "患者本人",
                Reliability = "可靠",
            },
            Status = "draft",
            CreatedAt = now,
            UpdatedAt = now,
        };
        Records.Insert(0, record);
        Current = record;
        SaveRecordsNow();
        AppLog.Action("record_create", $"record={LogRedactor.ShortId(record.Id)} template={tpl.Id}");
        return record;
    }

    /// <summary>Makes a copy of an existing case (new id, "(副本)" not added to patient name).</summary>
    public CaseRecord DuplicateRecord(string id)
    {
        Flush();
        var source = Records.FirstOrDefault(r => r.Id == id) ?? throw new InvalidOperationException("病历不存在");
        var json = AppJson.Serialize(source);
        var copy = NormalizeStored(AppJson.Deserialize<CaseRecord>(json) ?? new CaseRecord());
        var now = RecordEngine.NowIso();
        copy.Id = RecordEngine.NewId();
        copy.CreatedAt = now;
        copy.UpdatedAt = now;
        copy.Status = "draft";
        copy.Checklist = new Dictionary<string, bool>(); // checklist is a self-assessment for the new case
        Records.Insert(0, copy);
        SaveRecordsNow();
        AppLog.Action("record_duplicate", $"source={LogRedactor.ShortId(id)} copy={LogRedactor.ShortId(copy.Id)} template={copy.TemplateId}");
        return copy;
    }

    public bool OpenRecord(string id)
    {
        Flush();
        Current = Records.FirstOrDefault(r => r.Id == id);
        if (Current is not null)
            AppLog.Action("record_open", $"record={LogRedactor.ShortId(Current.Id)} template={Current.TemplateId}");
        return Current is not null;
    }

    public void CloseEditor()
    {
        Flush();
        if (Current is not null) AppLog.Action("record_close", $"record={LogRedactor.ShortId(Current.Id)}");
        Current = null;
    }

    public void Mutate(Action<CaseRecord> mutate)
    {
        if (Current is null) return;
        mutate(Current);
        Current.UpdatedAt = RecordEngine.NowIso();
        ScheduleSave();
    }

    public void DeleteRecord(string id)
    {
        var record = Records.FirstOrDefault(r => r.Id == id);
        if (record is null) return;
        Records.Remove(record);
        if (Current?.Id == id) Current = null;
        SaveRecordsNow();
        // Record a local tombstone; it is pushed as cloud deleted.json so the next sync will not pull this record back.
        DeletedRecords.RemoveAll(d => d is not null && d.Id == id);
        DeletedRecords.Add(new DeletedRecord { Id = id, DeletedAt = RecordEngine.NowIso() });
        SaveDeleted();
        AppLog.Action("record_delete", $"record={LogRedactor.ShortId(record.Id)} template={record.TemplateId} tombstone=true");
    }

    // ------------------------------------------------------------ import/export

    public string ExportCurrentJson()
    {
        if (Current is null) return "";
        Flush();
        var text = RecordEngine.ExportRecordJson(Current);
        AppLog.Action("export_record_json", $"record={LogRedactor.ShortId(Current.Id)} chars={text.Length}");
        return text;
    }

    public string ExportCurrentText()
    {
        if (Current is null) return "";
        var tpl = TemplateFor(Current.TemplateId);
        var text = tpl is null ? "" : RecordEngine.FormatText(Current, tpl, Catalog);
        AppLog.Action("export_record_text", $"record={LogRedactor.ShortId(Current.Id)} chars={text.Length}");
        return text;
    }

    public string ExportBackupJson()
    {
        Flush();
        var text = RecordEngine.ExportBackupJson(Records);
        AppLog.Action("export_backup", $"records={Records.Count} chars={text.Length}");
        return text;
    }

    public ImportResult ImportJson(string text)
    {
        AppLog.Action("import_start", $"chars={text.Length}");
        List<CaseRecord> parsed;
        try
        {
            parsed = RecordEngine.ParseImport(text);
        }
        catch (Exception e) when (e is InvalidDataException or System.Text.Json.JsonException)
        {
            AppLog.Error("Data", "import failed", e);
            return new ImportResult { Message = "导入失败：" + e.Message };
        }

        var known = Catalog.Templates.ToDictionary(t => t.Id);
        var supported = parsed.Where(r => r is not null && !string.IsNullOrWhiteSpace(r.Id) && known.ContainsKey(r.TemplateId)).ToList();
        var invalid = parsed.Count - supported.Count;
        if (supported.Count == 0)
        {
            AppLog.Info("Data", $"import result no supported records parsed={parsed.Count} invalid={invalid}");
            return new ImportResult { Parsed = parsed.Count, Invalid = invalid, Message = $"未找到可导入的病历（模板不受支持或文件为空，共 {parsed.Count} 份无法识别）" };
        }

        var map = Records.ToDictionary(r => r.Id);
        var now = RecordEngine.NowIso();
        var added = 0;
        var updated = 0;
        var skipped = 0;
        foreach (var raw in supported)
        {
            var rec = NormalizeStored(raw);
            rec.TemplateName = known[rec.TemplateId].Name;
            if (string.IsNullOrWhiteSpace(rec.CreatedAt)) rec.CreatedAt = now;
            if (string.IsNullOrWhiteSpace(rec.UpdatedAt)) rec.UpdatedAt = now;
            if (!map.TryGetValue(rec.Id, out var existing))
            {
                map[rec.Id] = rec;
                added++;
            }
            else if (string.CompareOrdinal(rec.UpdatedAt, existing.UpdatedAt) > 0)
            {
                map[rec.Id] = rec;
                updated++;
            }
            else skipped++;
        }
        var currentId = Current?.Id;
        if (added + updated == 0)
        {
            AppLog.Info("Data", $"import result no changes parsed={parsed.Count} skipped={skipped} invalid={invalid}");
            return new ImportResult
            {
                Parsed = parsed.Count, Invalid = invalid, Skipped = skipped,
                Message = $"未导入新病历：文件中的 {supported.Count} 份病历已存在或版本较旧",
            };
        }
        Records = map.Values.OrderByDescending(r => r.UpdatedAt, StringComparer.Ordinal).ToList();
        if (currentId is not null && map.TryGetValue(currentId, out var current)) Current = current;
        SaveRecordsNow();
        var sb = $"导入完成：新增 {added} 份，更新 {updated} 份";
        if (skipped > 0) sb += $"，跳过重复或较旧 {skipped} 份";
        if (invalid > 0) sb += $"，忽略无法识别 {invalid} 份";
        AppLog.Info("Data", $"import result added={added} updated={updated} skipped={skipped} invalid={invalid}");
        return new ImportResult { Added = added, Updated = updated, Skipped = skipped, Invalid = invalid, Parsed = parsed.Count, Message = sb };
    }

    // ------------------------------------------------------------------ settings

    public void SaveTheme(string theme) => SaveTheme(theme, Settings.ThemeColor);

    public void SaveTheme(string theme, string? colorId)
    {
        Settings.Theme = theme is "light" or "dark" ? theme : "system";
        if (!string.IsNullOrWhiteSpace(colorId)) Settings.ThemeColor = colorId;
        Settings.SyncSettingsUpdatedAt = RecordEngine.NowIso();
        SaveSettingsFile();
        AppLog.Action("theme_mode", $"mode={Settings.Theme} color={Settings.ThemeColor}");
    }

    public void SaveThemeColor(string colorId)
    {
        Settings.ThemeColor = string.IsNullOrWhiteSpace(colorId) ? "teal" : colorId;
        Settings.SyncSettingsUpdatedAt = RecordEngine.NowIso();
        SaveSettingsFile();
        AppLog.Action("theme_color", $"color={Settings.ThemeColor}");
    }

    public void SaveUpdatePrefs(string channel, bool autoCheck)
    {
        Settings.UpdateChannel = channel == "beta" ? "beta" : "stable";
        Settings.AutoCheckUpdate = autoCheck;
        Settings.SyncSettingsUpdatedAt = RecordEngine.NowIso();
        SaveSettingsFile();
        AppLog.Action("update_prefs", $"channel={Settings.UpdateChannel} autoCheck={autoCheck}");
    }

    public void SaveSettings(AppSettings settings, string apiKey)
    {
        var previous = Settings;
        settings.PresetId = settings.PresetId.Trim();
        settings.BaseUrl = settings.BaseUrl.Trim();
        settings.Model = settings.Model.Trim();
        settings.Temperature = Math.Clamp(settings.Temperature, 0.0, 1.0);
        // Non-AI fields are owned by their dedicated settings pages; keep them intact.
        settings.Theme = previous.Theme;
        settings.ThemeColor = previous.ThemeColor;
        settings.UpdateChannel = previous.UpdateChannel;
        settings.AutoCheckUpdate = previous.AutoCheckUpdate;
        settings.TermsAcceptedVersion = previous.TermsAcceptedVersion;
        settings.LastSyncAt = previous.LastSyncAt;
        settings.SyncSettingsUpdatedAt = previous.SyncSettingsUpdatedAt;
        var aiChanged = previous.PresetId != settings.PresetId || previous.BaseUrl != settings.BaseUrl ||
                        previous.Model != settings.Model || Math.Abs(previous.Temperature - settings.Temperature) > 0.0001;
        if (aiChanged) settings.SyncSettingsUpdatedAt = RecordEngine.NowIso();
        var key = (apiKey ?? "").Trim();
        Settings = settings;
        ApiKey = key;
        try
        {
            File.WriteAllText(_settingsFile, AppJson.Serialize(settings));
            if (key.Length == 0)
            {
                if (File.Exists(_secretFile)) File.Delete(_secretFile);
            }
            else
            {
                var protectedText = SecretProtector.ProtectString(key);
                if (protectedText.Length > 0) File.WriteAllText(_secretFile, protectedText);
            }
        }
        catch (Exception e)
        {
            // Settings stay applied for this session even if disk persistence fails.
            AppLog.Error("Store", "save AI settings failed", e);
        }
        AppLog.Action("ai_settings_save", $"preset={settings.PresetId} model={settings.Model} temperature={settings.Temperature} keyProvided={key.Length > 0}");
    }

    // -------------------------------------------------------- sync / terms

    public SyncableSettings CurrentSyncableSettings() => new()
    {
        ThemeMode = Settings.Theme,
        ThemeColor = Settings.ThemeColor,
        AiPresetId = Settings.PresetId,
        AiBaseUrl = Settings.BaseUrl,
        AiModel = Settings.Model,
        AiTemperature = Settings.Temperature,
        UpdateChannel = Settings.UpdateChannel,
        AutoCheckUpdate = Settings.AutoCheckUpdate,
    };

    public void ApplySyncedSettings(SyncableSettings s, string updatedAt)
    {
        if (!string.IsNullOrWhiteSpace(updatedAt)) Settings.SyncSettingsUpdatedAt = updatedAt;
        Settings.Theme = s.ThemeMode is "light" or "dark" ? s.ThemeMode : "system";
        Settings.ThemeColor = string.IsNullOrWhiteSpace(s.ThemeColor) ? "teal" : s.ThemeColor;
        Settings.PresetId = s.AiPresetId;
        Settings.BaseUrl = s.AiBaseUrl;
        Settings.Model = s.AiModel;
        Settings.Temperature = Math.Clamp(s.AiTemperature, 0.0, 1.0);
        Settings.UpdateChannel = s.UpdateChannel == "beta" ? "beta" : "stable";
        Settings.AutoCheckUpdate = s.AutoCheckUpdate;
        SaveSettingsFile();
    }

    public void SaveSync(SyncConfig config, SyncSecrets creds)
    {
        config.WebdavUrl = config.WebdavUrl.Trim();
        config.WebdavUsername = config.WebdavUsername.Trim();
        config.RemoteDir = config.RemoteDir.Trim().Trim('/');
        if (config.RemoteDir.Length == 0) config.RemoteDir = "easycase-sync";
        config.S3Endpoint = config.S3Endpoint.Trim();
        config.S3Region = config.S3Region.Trim();
        if (config.S3Region.Length == 0) config.S3Region = "us-east-1";
        config.S3Bucket = config.S3Bucket.Trim();
        config.S3Prefix = config.S3Prefix.Trim().Trim('/');
        Sync = config;
        SyncCreds = creds;
        try { File.WriteAllText(_syncFile, AppJson.Serialize(Sync)); }
        catch (Exception e) { AppLog.Error("Store", "save sync config failed", e); }
        try
        {
            var protectedText = SecretProtector.ProtectString(AppJson.Serialize(creds));
            if (protectedText.Length > 0) File.WriteAllText(_syncSecretFile, protectedText);
        }
        catch (Exception e) { AppLog.Error("Store", "save sync secrets failed", e); }
        AppLog.Action("sync_setup_save", $"provider={config.Provider} records={config.SyncRecords} settings={config.SyncSettings} apiKeys={config.SyncApiKeys} aiUsage={config.SyncAiUsage} auto={config.AutoSync}");
    }

    public void SaveLastSync(string at)
    {
        Settings.LastSyncAt = at;
        SaveSettingsFile();
    }

    public void ReplaceRecords(List<CaseRecord> records)
    {
        Flush();
        var currentId = Current?.Id;
        Records = records.Where(r => r is not null).Select(NormalizeStored)
            .OrderByDescending(r => r.UpdatedAt, StringComparer.Ordinal).ToList();
        if (currentId is not null) Current = Records.FirstOrDefault(r => r.Id == currentId);
        SaveRecordsNow();
    }

    public void AcceptTerms(string version)
    {
        Settings.TermsAcceptedVersion = version;
        SaveSettingsFile();
        AppLog.Action("terms_accept", $"version={version}");
    }

    // ---------------------------------------------- online OCR / voice input

    private static void SaveSecretFile(string path, string value)
    {
        try
        {
            if (string.IsNullOrEmpty(value))
            {
                if (File.Exists(path)) File.Delete(path);
                return;
            }
            var protectedText = SecretProtector.ProtectString(value);
            if (protectedText.Length > 0) File.WriteAllText(path, protectedText);
        }
        catch { }
    }

    public void SaveAiApiKey(string key)
    {
        ApiKey = (key ?? "").Trim();
        SaveSecretFile(_secretFile, ApiKey);
    }

    public void SaveOcrApiKey(string key)
    {
        OcrApiKey = (key ?? "").Trim();
        SaveSecretFile(_ocrSecretFile, OcrApiKey);
    }

    public void SaveVoiceApiKey(string key)
    {
        VoiceApiKey = (key ?? "").Trim();
        SaveSecretFile(_voiceSecretFile, VoiceApiKey);
    }

    public void SaveOcrSettings(string presetId, string baseUrl, string model, string? newApiKey)
    {
        Settings.OcrPresetId = presetId.Trim();
        Settings.OcrBaseUrl = baseUrl.Trim();
        Settings.OcrModel = model.Trim();
        if (newApiKey is not null)
        {
            OcrApiKey = newApiKey.Trim();
            SaveSecretFile(_ocrSecretFile, OcrApiKey);
        }
        SaveSettingsFile();
        AppLog.Action("ocr_settings_save", $"preset={Settings.OcrPresetId} model={Settings.OcrModel} keyProvided={newApiKey is not null}");
    }

    public void SaveVoiceSettings(string presetId, string baseUrl, string model, string? newApiKey)
    {
        Settings.VoicePresetId = presetId.Trim();
        Settings.VoiceBaseUrl = baseUrl.Trim();
        Settings.VoiceModel = model.Trim();
        if (newApiKey is not null)
        {
            VoiceApiKey = newApiKey.Trim();
            SaveSecretFile(_voiceSecretFile, VoiceApiKey);
        }
        SaveSettingsFile();
        AppLog.Action("voice_settings_save", $"preset={Settings.VoicePresetId} model={Settings.VoiceModel} keyProvided={newApiKey is not null}");
    }
}
