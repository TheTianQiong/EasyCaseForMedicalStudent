using System.Globalization;

namespace EasyCase.Core;

/// <summary>
/// Local-only AI usage statistics (counts/lengths/durations only; never stores prompts, replies or keys).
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
}

public static class AiUsage
{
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

    public static AiUsageDoc Record(
        AiUsageDoc doc,
        string mode,
        string templateName = "",
        int inputChars = 0,
        int outputChars = 0,
        bool success = true,
        long durationMs = 0,
        int suggestions = 0,
        string dateKey = "")
    {
        doc ??= new AiUsageDoc();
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
        return doc;
    }

    public static AiUsageDoc RecordApplied(AiUsageDoc doc, int count)
    {
        doc ??= new AiUsageDoc();
        if (count > 0) doc.TotalApplied += count;
        return doc;
    }

    public static AiUsageSummary Summarize(AiUsageDoc doc, DateTime? today = null, int days = 14)
    {
        doc ??= new AiUsageDoc();
        var known = new HashSet<string>(AllModes, StringComparer.Ordinal);
        var modeKeys = AllModes.Concat(doc.ModeUsage.Keys.Where(k => !known.Contains(k))).Distinct().ToList();
        var modes = new List<AiModeSummary>();
        foreach (var key in modeKeys)
        {
            if (!doc.ModeUsage.TryGetValue(key, out var m) || m is null || m.Calls <= 0) continue;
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
            doc.DailyCounts.TryGetValue(key, out var count);
            daily.Add(new AiDaySummary { Date = key, Label = $"{d.Month}/{d.Day}", Count = count });
        }
        var templates = doc.TemplateUsage
            .Where(kv => kv.Value > 0)
            .Select(kv => new AiTemplateSummary { Name = kv.Key, Calls = kv.Value })
            .OrderByDescending(t => t.Calls)
            .ToList();
        return new AiUsageSummary
        {
            TotalCalls = doc.TotalCalls,
            SuccessCalls = doc.SuccessCalls,
            FailedCalls = doc.FailedCalls,
            HitRate = doc.TotalCalls > 0 ? (double)doc.SuccessCalls / doc.TotalCalls : 0,
            TotalInputChars = doc.TotalInputChars,
            TotalOutputChars = doc.TotalOutputChars,
            OutputInputRatio = doc.TotalInputChars > 0 ? (double)doc.TotalOutputChars / doc.TotalInputChars : 0,
            AvgDurationMs = doc.TotalCalls > 0 ? doc.TotalDurationMs / doc.TotalCalls : 0,
            TotalDurationMs = doc.TotalDurationMs,
            TotalSuggestions = doc.TotalSuggestions,
            TotalApplied = doc.TotalApplied,
            AdoptionRate = doc.TotalSuggestions > 0 ? (double)doc.TotalApplied / doc.TotalSuggestions : 0,
            Modes = modes,
            Daily = daily,
            Templates = templates,
        };
    }
}
