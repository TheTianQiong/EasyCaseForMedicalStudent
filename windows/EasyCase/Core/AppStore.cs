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
    public CaseRecord? Current { get; private set; }
    public AppSettings Settings { get; private set; } = new();
    public string ApiKey { get; private set; } = "";

    private readonly string _casesFile;
    private readonly string _settingsFile;
    private readonly string _secretFile;
    private readonly DispatcherQueueTimer? _saveTimer;

    public AppStore()
    {
        DataDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "EasyCase");
        Directory.CreateDirectory(DataDir);
        _casesFile = Path.Combine(DataDir, "cases.json");
        _settingsFile = Path.Combine(DataDir, "settings.json");
        _secretFile = Path.Combine(DataDir, "secrets.dat");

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
        LoadCases();
        LoadSettings();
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
        Catalog = AppJson.Deserialize<Catalog>(File.ReadAllText(path))
                  ?? throw new InvalidDataException("模板库 catalog.json 解析失败。");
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
        try
        {
            if (File.Exists(_secretFile)) ApiKey = SecretProtector.UnprotectString(File.ReadAllText(_secretFile));
        }
        catch { ApiKey = ""; }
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
        }
        catch
        {
            // Keep the app usable even if the disk is temporarily unavailable.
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
        return copy;
    }

    public bool OpenRecord(string id)
    {
        Flush();
        Current = Records.FirstOrDefault(r => r.Id == id);
        return Current is not null;
    }

    public void CloseEditor()
    {
        Flush();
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
    }

    // ------------------------------------------------------------ import/export

    public string ExportCurrentJson()
    {
        if (Current is null) return "";
        Flush();
        return RecordEngine.ExportRecordJson(Current);
    }

    public string ExportCurrentText()
    {
        if (Current is null) return "";
        var tpl = TemplateFor(Current.TemplateId);
        return tpl is null ? "" : RecordEngine.FormatText(Current, tpl, Catalog);
    }

    public string ExportBackupJson()
    {
        Flush();
        return RecordEngine.ExportBackupJson(Records);
    }

    public ImportResult ImportJson(string text)
    {
        List<CaseRecord> parsed;
        try
        {
            parsed = RecordEngine.ParseImport(text);
        }
        catch (Exception e) when (e is InvalidDataException or System.Text.Json.JsonException)
        {
            return new ImportResult { Message = "导入失败：" + e.Message };
        }

        var known = Catalog.Templates.ToDictionary(t => t.Id);
        var supported = parsed.Where(r => r is not null && !string.IsNullOrWhiteSpace(r.Id) && known.ContainsKey(r.TemplateId)).ToList();
        var invalid = parsed.Count - supported.Count;
        if (supported.Count == 0)
            return new ImportResult { Parsed = parsed.Count, Invalid = invalid, Message = $"未找到可导入的病历（模板不受支持或文件为空，共 {parsed.Count} 份无法识别）" };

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
        return new ImportResult { Added = added, Updated = updated, Skipped = skipped, Invalid = invalid, Parsed = parsed.Count, Message = sb };
    }

    // ------------------------------------------------------------------ settings

    public void SaveTheme(string theme)
    {
        Settings.Theme = theme is "light" or "dark" ? theme : "system";
        try { File.WriteAllText(_settingsFile, AppJson.Serialize(Settings)); }
        catch { /* keep in-memory theme even if disk is unavailable */ }
    }

    public void SaveUpdatePrefs(string channel, bool autoCheck)
    {
        Settings.UpdateChannel = channel == "beta" ? "beta" : "stable";
        Settings.AutoCheckUpdate = autoCheck;
        try { File.WriteAllText(_settingsFile, AppJson.Serialize(Settings)); }
        catch { /* keep in-memory preferences even if disk is unavailable */ }
    }

    public void SaveSettings(AppSettings settings, string apiKey)
    {
        settings.PresetId = settings.PresetId.Trim();
        settings.BaseUrl = settings.BaseUrl.Trim();
        settings.Model = settings.Model.Trim();
        settings.Temperature = Math.Clamp(settings.Temperature, 0.0, 1.0);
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
        catch
        {
            // Settings stay applied for this session even if disk persistence fails.
        }
    }
}
