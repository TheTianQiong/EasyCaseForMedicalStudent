using System.Globalization;

namespace EasyCase.Core;

/// <summary>
/// AI usage statistics (counts/lengths/durations only; never stores prompts, replies or keys).
/// Each installation owns one <see cref="AiUsageDevice"/> entry and caches peer entries pulled from cloud
/// `ai-usage.json`; <see cref="AiUsage.Summarize"/> aggregates local + synced peer devices.
/// Mirrors Android `core/AiUsage.kt` and is covered by CoreCheck tests.
/// </summary>
public sealed class AiModeUsage
{
    public long Calls { get; set; }
    public long Success { get; set; }
    public long Failed { get; set; }
    public long InputChars { get; set; }
    public long OutputChars { get; set; }
    public long DurationMs { get; set; }
    public long Suggestions { get; set; }
}

/// <summary>Per-device usage snapshot uploaded to / merged from cloud `ai-usage.json`.</summary>
public sealed class AiUsageDevice
{
    public string Id { get; set; } = "";
    public string Name { get; set; } = "";
    public string Platform { get; set; } = ""; // windows | android
    public string UpdatedAt { get; set; } = "";
    public long TotalCalls { get; set; }
    public long SuccessCalls { get; set; }
    public long FailedCalls { get; set; }
    public long TotalInputChars { get; set; }
    public long TotalOutputChars { get; set; }
    public long TotalDurationMs { get; set; }
    public long TotalSuggestions { get; set; }
    public long TotalApplied { get; set; }
    public Dictionary<string, AiModeUsage> ModeUsage { get; set; } = new();
    public Dictionary<string, long> TemplateUsage { get; set; } = new();
    public Dictionary<string, long> DailyCounts { get; set; } = new();
}

/// <summary>Cloud `ai-usage.json`: list of per-device snapshots (each device only updates its own entry).</summary>
public sealed class AiUsageSyncEnvelope
{
    public string Kind { get; set; } = AiUsage.KindAiUsage;
    public int SchemaVersion { get; set; } = 1;
    public string UpdatedAt { get; set; } = "";
    public List<AiUsageDevice> Devices { get; set; } = new();
}

public sealed class AiUsageDoc
{
    public long TotalCalls { get; set; }
    public long SuccessCalls { get; set; }
    public long FailedCalls { get; set; }
    public long TotalInputChars { get; set; }
    public long TotalOutputChars { get; set; }
    public long TotalDurationMs { get; set; }
    public long TotalSuggestions { get; set; }
    public long TotalApplied { get; set; }
    public Dictionary<string, AiModeUsage> ModeUsage { get; set; } = new();
    public Dictionary<string, long> TemplateUsage { get; set; } = new();
    public Dictionary<string, long> DailyCounts { get; set; } = new();
    // Local device identity + per-device snapshots (local entry mirrors the local totals above; others are synced peers).
    public string DeviceId { get; set; } = "";
    public string DeviceName { get; set; } = "";
    public string Platform { get; set; } = "";
    public Dictionary<string, AiUsageDevice> Devices { get; set; } = new();
}

public sealed class AiModeSummary
{
    public string Mode { get; set; } = "";
    public string Label { get; set; } = "";
    public long Calls { get; set; }
    public long Success { get; set; }
    public long Failed { get; set; }
    public long InputChars { get; set; }
    public long OutputChars { get; set; }
    public long DurationMs { get; set; }
}

public sealed class AiDaySummary
{
    public string Date { get; set; } = "";
    public string Label { get; set; } = "";
    public long Count { get; set; }
}

public sealed class AiTemplateSummary
{
    public string Name { get; set; } = "";
    public long Calls { get; set; }
}

public sealed class AiDeviceSummary
{
    public string Id { get; set; } = "";
    public string Name { get; set; } = "";
    public string Platform { get; set; } = "";
    public string PlatformLabel { get; set; } = "";
    public bool IsLocal { get; set; }
    public long Calls { get; set; }
    public long SuccessCalls { get; set; }
    public long FailedCalls { get; set; }
    public long InputChars { get; set; }
    public long OutputChars { get; set; }
    public long DurationMs { get; set; }
    public long Suggestions { get; set; }
    public long Applied { get; set; }
    public string UpdatedAt { get; set; } = "";
    public string LastActiveDate { get; set; } = "";
}

public sealed class AiUsageSummary
{
    public long TotalCalls { get; set; }
    public long SuccessCalls { get; set; }
    public long FailedCalls { get; set; }
    public double HitRate { get; set; }
    public long TotalInputChars { get; set; }
    public long TotalOutputChars { get; set; }
    public double OutputInputRatio { get; set; }
    public long AvgDurationMs { get; set; }
    public long TotalDurationMs { get; set; }
    public long TotalSuggestions { get; set; }
    public long TotalApplied { get; set; }
    public double AdoptionRate { get; set; }
    public List<AiModeSummary> Modes { get; set; } = new();
    public List<AiDaySummary> Daily { get; set; } = new();
    public List<AiTemplateSummary> Templates { get; set; } = new();
    public List<AiDeviceSummary> Devices { get; set; } = new();
}

public static class AiUsage
{
    public const string KindAiUsage = "easycase.ai-usage";
    public const string ModeReview = "review";
    public const string ModeComplete = "complete";
    public const string ModePolish = "polish";
    public const string ModeChat = "chat";
    public const string ModeOcrOrganize = "ocr";
    public const string ModeConsult = "consult";
    public const string ModeTest = "test";
    public const string ModeOcrOnline = "ocr_online";
    public const string ModeVoiceOnline = "voice_online";

    public static readonly string[] AllModes =
    {
        ModeReview, ModeComplete, ModePolish, ModeChat, ModeOcrOrganize,
        ModeConsult, ModeTest, ModeOcrOnline, ModeVoiceOnline,
    };

    public static string ModeLabel(string mode) => mode switch
    {
        ModeReview => "审核病历",
        ModeComplete => "补全空白",
        ModePolish => "润色文字",
        ModeChat => "病历问答",
        ModeOcrOrganize => "拍照识病整理",
        ModeConsult => "智能问诊",
        ModeTest => "连接测试",
        ModeOcrOnline => "在线 AI OCR",
        ModeVoiceOnline => "在线语音转写",
        _ => string.IsNullOrWhiteSpace(mode) ? "其他" : mode,
    };

    public static string PlatformLabel(string? platform) => (platform ?? "").Trim().ToLowerInvariant() switch
    {
        "windows" => "Windows",
        "android" => "Android",
        "ios" => "iOS",
        "macos" => "macOS",
        _ => "其他设备",
    };

    public static string DeviceDisplayName(string? name, string? platform)
    {
        var trimmed = (name ?? "").Trim();
        if (trimmed.Length > 0) return trimmed.Length > 40 ? trimmed[..40] : trimmed;
        return (platform ?? "").Trim().ToLowerInvariant() switch
        {
            "windows" => "Windows 设备",
            "android" => "Android 设备",
            _ => "未知设备",
        };
    }

    public static string DeviceKey(AiUsageDoc doc)
    {
        var id = (doc.DeviceId ?? "").Trim();
        return id.Length > 0 ? id : "local";
    }

    /// <summary>Snapshot of this installation's local totals for cloud sync / device breakdown.</summary>
    public static AiUsageDevice LocalDevice(AiUsageDoc doc, string? updatedAt = null)
    {
        doc ??= new AiUsageDoc();
        var key = DeviceKey(doc);
        var platform = (doc.Platform ?? "").Trim().ToLowerInvariant();
        doc.Devices ??= new Dictionary<string, AiUsageDevice>();
        doc.Devices.TryGetValue(key, out var existing);
        var stamp = !string.IsNullOrWhiteSpace(updatedAt) ? updatedAt! : (existing?.UpdatedAt ?? "");
        return new AiUsageDevice
        {
            Id = key,
            Name = DeviceDisplayName(doc.DeviceName, platform),
            Platform = platform,
            UpdatedAt = stamp,
            TotalCalls = doc.TotalCalls,
            SuccessCalls = doc.SuccessCalls,
            FailedCalls = doc.FailedCalls,
            TotalInputChars = doc.TotalInputChars,
            TotalOutputChars = doc.TotalOutputChars,
            TotalDurationMs = doc.TotalDurationMs,
            TotalSuggestions = doc.TotalSuggestions,
            TotalApplied = doc.TotalApplied,
            ModeUsage = doc.ModeUsage ?? new Dictionary<string, AiModeUsage>(),
            TemplateUsage = doc.TemplateUsage ?? new Dictionary<string, long>(),
            DailyCounts = doc.DailyCounts ?? new Dictionary<string, long>(),
        };
    }

    private static void WithLocalEntry(AiUsageDoc doc, string updatedAt)
    {
        doc.Devices ??= new Dictionary<string, AiUsageDevice>();
        var key = DeviceKey(doc);
        var next = new Dictionary<string, AiUsageDevice>(StringComparer.Ordinal);
        foreach (var (k, v) in doc.Devices)
            if (!string.IsNullOrWhiteSpace(k) && k != key && k != "local" && v is not null) next[k] = v;
        next[key] = LocalDevice(doc, updatedAt);
        doc.Devices = next.OrderBy(kv => kv.Key, StringComparer.Ordinal).ToDictionary(kv => kv.Key, kv => kv.Value);
    }

    /// <summary>
    /// Sets/refreshes the stable local device identity (id/name/platform) and migrates legacy local stats
    /// into the device snapshot map without changing local totals.
    /// </summary>
    public static AiUsageDoc EnsureDevice(AiUsageDoc doc, string? deviceId, string? deviceName, string? platform, string? nowIso = null)
    {
        doc ??= new AiUsageDoc();
        var id = (deviceId ?? "").Trim();
        if (id.Length == 0) return doc;
        var oldId = (doc.DeviceId ?? "").Trim();
        doc.DeviceId = id;
        var cleanName = (deviceName ?? "").Trim();
        doc.DeviceName = cleanName.Length > 60 ? cleanName[..60] : cleanName;
        doc.Platform = (platform ?? "").Trim().ToLowerInvariant();
        doc.Devices ??= new Dictionary<string, AiUsageDevice>();
        doc.Devices.TryGetValue(id, out var existing);
        var stamp = !string.IsNullOrWhiteSpace(existing?.UpdatedAt)
            ? existing!.UpdatedAt
            : (!string.IsNullOrWhiteSpace(nowIso) ? nowIso! : RecordEngine.NowIso());
        var peers = doc.Devices
            .Where(kv => !string.IsNullOrWhiteSpace(kv.Key) && kv.Key != "local" && kv.Key != id && kv.Key != oldId && kv.Value is not null)
            .ToDictionary(kv => kv.Key, kv => kv.Value);
        peers[id] = LocalDevice(doc, stamp);
        doc.Devices = peers.OrderBy(kv => kv.Key, StringComparer.Ordinal).ToDictionary(kv => kv.Key, kv => kv.Value);
        return doc;
    }

    public static AiUsageDoc Record(
        AiUsageDoc doc,
        string mode,
        string templateName = "",
        int inputChars = 0,
        int outputChars = 0,
        bool success = true,
        long durationMs = 0,
        int suggestions = 0,
        string dateKey = "",
        string timestampIso = "")
    {
        doc ??= new AiUsageDoc();
        doc.ModeUsage ??= new Dictionary<string, AiModeUsage>();
        doc.TemplateUsage ??= new Dictionary<string, long>();
        doc.DailyCounts ??= new Dictionary<string, long>();
        var key = string.IsNullOrWhiteSpace(mode) ? "other" : mode.Trim();
        var inChars = Math.Max(0, inputChars);
        var outChars = Math.Max(0, outputChars);
        var dur = Math.Max(0, durationMs);
        var sug = Math.Max(0, suggestions);
        if (!doc.ModeUsage.TryGetValue(key, out var old) || old is null) old = new AiModeUsage();
        doc.ModeUsage[key] = new AiModeUsage
        {
            Calls = old.Calls + 1,
            Success = old.Success + (success ? 1 : 0),
            Failed = old.Failed + (success ? 0 : 1),
            InputChars = old.InputChars + inChars,
            OutputChars = old.OutputChars + outChars,
            DurationMs = old.DurationMs + dur,
            Suggestions = old.Suggestions + sug,
        };
        var template = (templateName ?? "").Trim();
        if (template.Length > 0)
        {
            doc.TemplateUsage.TryGetValue(template, out var prev);
            doc.TemplateUsage[template] = prev + 1;
        }
        var day = string.IsNullOrWhiteSpace(dateKey)
            ? DateTime.Now.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture)
            : dateKey.Trim();
        doc.DailyCounts.TryGetValue(day, out var dayPrev);
        doc.DailyCounts[day] = dayPrev + 1;
        doc.TotalCalls += 1;
        if (success) doc.SuccessCalls += 1; else doc.FailedCalls += 1;
        doc.TotalInputChars += inChars;
        doc.TotalOutputChars += outChars;
        doc.TotalDurationMs += dur;
        doc.TotalSuggestions += sug;
        WithLocalEntry(doc, string.IsNullOrWhiteSpace(timestampIso) ? RecordEngine.NowIso() : timestampIso);
        return doc;
    }

    public static AiUsageDoc RecordApplied(AiUsageDoc doc, int count, string timestampIso = "")
    {
        doc ??= new AiUsageDoc();
        if (count <= 0) return doc;
        doc.TotalApplied += count;
        WithLocalEntry(doc, string.IsNullOrWhiteSpace(timestampIso) ? RecordEngine.NowIso() : timestampIso);
        return doc;
    }

    /// <summary>
    /// Merges cloud device snapshots with local state for sync:
    /// this installation's entry always comes from its own local totals; peer entries keep the newer updatedAt.
    /// </summary>
    public static AiUsageDoc MergeForSync(AiUsageDoc doc, IReadOnlyList<AiUsageDevice>? remoteDevices, string nowIso)
    {
        doc ??= new AiUsageDoc();
        doc.Devices ??= new Dictionary<string, AiUsageDevice>();
        var localId = DeviceKey(doc);
        var merged = new Dictionary<string, AiUsageDevice>(StringComparer.Ordinal);
        foreach (var (key, device) in doc.Devices)
            if (!string.IsNullOrWhiteSpace(key) && key != "local" && key != localId && device is not null) merged[key] = device;
        if (remoteDevices is not null)
        {
            foreach (var remote in remoteDevices)
            {
                if (remote is null || string.IsNullOrWhiteSpace(remote.Id) || remote.Id == "local" || remote.Id == localId) continue;
                if (!merged.TryGetValue(remote.Id, out var old) || string.CompareOrdinal(remote.UpdatedAt ?? "", old.UpdatedAt ?? "") >= 0)
                    merged[remote.Id] = remote;
            }
        }
        var localStamp = doc.Devices.TryGetValue(localId, out var ownEntry) ? (ownEntry?.UpdatedAt ?? "").Trim() : "";
        if (localStamp.Length == 0) localStamp = nowIso;
        merged[localId] = LocalDevice(doc, localStamp);
        return new AiUsageDoc
        {
            TotalCalls = doc.TotalCalls,
            SuccessCalls = doc.SuccessCalls,
            FailedCalls = doc.FailedCalls,
            TotalInputChars = doc.TotalInputChars,
            TotalOutputChars = doc.TotalOutputChars,
            TotalDurationMs = doc.TotalDurationMs,
            TotalSuggestions = doc.TotalSuggestions,
            TotalApplied = doc.TotalApplied,
            ModeUsage = doc.ModeUsage,
            TemplateUsage = doc.TemplateUsage,
            DailyCounts = doc.DailyCounts,
            DeviceId = doc.DeviceId,
            DeviceName = doc.DeviceName,
            Platform = doc.Platform,
            Devices = merged.OrderBy(kv => kv.Key, StringComparer.Ordinal).ToDictionary(kv => kv.Key, kv => kv.Value),
        };
    }

    public static AiUsageSummary Summarize(AiUsageDoc doc, DateTime? today = null, int days = 14)
    {
        doc ??= new AiUsageDoc();
        doc.Devices ??= new Dictionary<string, AiUsageDevice>();
        var localKey = DeviceKey(doc);
        var devices = new List<AiUsageDevice> { LocalDevice(doc) };
        var seen = new HashSet<string>(StringComparer.Ordinal) { localKey };
        foreach (var (key, device) in doc.Devices)
        {
            if (string.IsNullOrWhiteSpace(key) || key == "local" || key == localKey || device is null) continue;
            var id = string.IsNullOrWhiteSpace(device.Id) ? key : device.Id;
            if (!seen.Add(id)) continue;
            devices.Add(new AiUsageDevice
            {
                Id = id,
                Name = DeviceDisplayName(device.Name, device.Platform),
                Platform = (device.Platform ?? "").Trim().ToLowerInvariant(),
                UpdatedAt = device.UpdatedAt ?? "",
                TotalCalls = device.TotalCalls,
                SuccessCalls = device.SuccessCalls,
                FailedCalls = device.FailedCalls,
                TotalInputChars = device.TotalInputChars,
                TotalOutputChars = device.TotalOutputChars,
                TotalDurationMs = device.TotalDurationMs,
                TotalSuggestions = device.TotalSuggestions,
                TotalApplied = device.TotalApplied,
                ModeUsage = device.ModeUsage ?? new Dictionary<string, AiModeUsage>(),
                TemplateUsage = device.TemplateUsage ?? new Dictionary<string, long>(),
                DailyCounts = device.DailyCounts ?? new Dictionary<string, long>(),
            });
        }

        long totalCalls = 0, successCalls = 0, failedCalls = 0, inputChars = 0, outputChars = 0, durationMs = 0, suggestions = 0, applied = 0;
        var aggregateModes = new Dictionary<string, AiModeUsage>(StringComparer.Ordinal);
        var aggregateTemplates = new Dictionary<string, long>(StringComparer.Ordinal);
        var aggregateDaily = new Dictionary<string, long>(StringComparer.Ordinal);
        foreach (var d in devices)
        {
            totalCalls += d.TotalCalls;
            successCalls += d.SuccessCalls;
            failedCalls += d.FailedCalls;
            inputChars += d.TotalInputChars;
            outputChars += d.TotalOutputChars;
            durationMs += d.TotalDurationMs;
            suggestions += d.TotalSuggestions;
            applied += d.TotalApplied;
            foreach (var (key, m) in d.ModeUsage)
            {
                if (m is null) continue;
                if (!aggregateModes.TryGetValue(key, out var old) || old is null) old = new AiModeUsage();
                aggregateModes[key] = new AiModeUsage
                {
                    Calls = old.Calls + m.Calls,
                    Success = old.Success + m.Success,
                    Failed = old.Failed + m.Failed,
                    InputChars = old.InputChars + m.InputChars,
                    OutputChars = old.OutputChars + m.OutputChars,
                    DurationMs = old.DurationMs + m.DurationMs,
                    Suggestions = old.Suggestions + m.Suggestions,
                };
            }
            foreach (var (name, count) in d.TemplateUsage)
                aggregateTemplates[name] = (aggregateTemplates.TryGetValue(name, out var prev) ? prev : 0) + count;
            foreach (var (date, count) in d.DailyCounts)
                aggregateDaily[date] = (aggregateDaily.TryGetValue(date, out var prev) ? prev : 0) + count;
        }

        var known = new HashSet<string>(AllModes, StringComparer.Ordinal);
        var modeKeys = AllModes.Concat(aggregateModes.Keys.Where(k => !known.Contains(k))).Distinct().ToList();
        var modes = new List<AiModeSummary>();
        foreach (var key in modeKeys)
        {
            if (!aggregateModes.TryGetValue(key, out var m) || m is null || m.Calls <= 0) continue;
            modes.Add(new AiModeSummary
            {
                Mode = key,
                Label = ModeLabel(key),
                Calls = m.Calls,
                Success = m.Success,
                Failed = m.Failed,
                InputChars = m.InputChars,
                OutputChars = m.OutputChars,
                DurationMs = m.DurationMs,
            });
        }
        modes = modes.OrderByDescending(m => m.Calls).ToList();
        var span = Math.Clamp(days, 1, 90);
        var day = (today ?? DateTime.Now).Date;
        var daily = new List<AiDaySummary>();
        for (var offset = span - 1; offset >= 0; offset--)
        {
            var d = day.AddDays(-offset);
            var key = d.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);
            aggregateDaily.TryGetValue(key, out var count);
            daily.Add(new AiDaySummary { Date = key, Label = $"{d.Month}/{d.Day}", Count = count });
        }
        var templates = aggregateTemplates
            .Where(kv => kv.Value > 0)
            .Select(kv => new AiTemplateSummary { Name = kv.Key, Calls = kv.Value })
            .OrderByDescending(t => t.Calls)
            .ToList();
        var deviceSummaries = devices.Select(d => new AiDeviceSummary
        {
            Id = d.Id,
            Name = DeviceDisplayName(d.Name, d.Platform),
            Platform = d.Platform,
            PlatformLabel = PlatformLabel(d.Platform),
            IsLocal = d.Id == localKey,
            Calls = d.TotalCalls,
            SuccessCalls = d.SuccessCalls,
            FailedCalls = d.FailedCalls,
            InputChars = d.TotalInputChars,
            OutputChars = d.TotalOutputChars,
            DurationMs = d.TotalDurationMs,
            Suggestions = d.TotalSuggestions,
            Applied = d.TotalApplied,
            UpdatedAt = d.UpdatedAt,
            LastActiveDate = d.DailyCounts.Keys.Where(k => !string.IsNullOrWhiteSpace(k)).OrderByDescending(k => k, StringComparer.Ordinal).FirstOrDefault() ?? "",
        }).OrderByDescending(d => d.Calls).ThenByDescending(d => d.IsLocal).ThenByDescending(d => d.LastActiveDate, StringComparer.Ordinal).ThenBy(d => d.Name, StringComparer.Ordinal).ToList();

        return new AiUsageSummary
        {
            TotalCalls = totalCalls,
            SuccessCalls = successCalls,
            FailedCalls = failedCalls,
            HitRate = totalCalls > 0 ? (double)successCalls / totalCalls : 0,
            TotalInputChars = inputChars,
            TotalOutputChars = outputChars,
            OutputInputRatio = inputChars > 0 ? (double)outputChars / inputChars : 0,
            AvgDurationMs = totalCalls > 0 ? durationMs / totalCalls : 0,
            TotalDurationMs = durationMs,
            TotalSuggestions = suggestions,
            TotalApplied = applied,
            AdoptionRate = suggestions > 0 ? (double)applied / suggestions : 0,
            Modes = modes,
            Daily = daily,
            Templates = templates,
            Devices = deviceSummaries,
        };
    }
}
